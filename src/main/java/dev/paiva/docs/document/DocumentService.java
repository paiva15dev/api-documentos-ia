package dev.paiva.docs.document;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.util.unit.DataSize;
import org.springframework.web.multipart.MultipartFile;

import dev.paiva.docs.document.DocumentExceptions.DocumentNotFoundException;
import dev.paiva.docs.document.DocumentExceptions.FileTooLargeException;
import dev.paiva.docs.document.DocumentExceptions.InvalidFileException;
import dev.paiva.docs.queue.DocumentJob;
import dev.paiva.docs.queue.OutboxWriter;
import dev.paiva.docs.storage.ObjectStorage;

/**
 * Regra de ouro deste serviço: nada de rede lenta (upload para o storage) com uma
 * transação aberta. Enviar 20 MB pode levar segundos; se a conexão do banco ficasse
 * presa esse tempo todo, poucos uploads simultâneos esgotariam o pool e travariam até
 * quem só quer listar documentos. Por isso cada acesso ao banco é uma transação curta
 * e o storage é chamado entre elas.
 */
@Service
public class DocumentService {

    private static final Logger log = LoggerFactory.getLogger(DocumentService.class);
    private static final byte[] PDF_MAGIC = "%PDF-".getBytes(StandardCharsets.US_ASCII);
    private static final int MAX_PAGE_SIZE = 100;

    private final DocumentRepository documents;
    private final OwnerScope scope;
    private final ObjectStorage storage;
    private final OutboxWriter outbox;
    private final long maxBytes;

    DocumentService(DocumentRepository documents, OwnerScope scope, ObjectStorage storage, OutboxWriter outbox,
            @Value("${app.documents.max-size}") DataSize maxSize) {
        this.documents = documents;
        this.scope = scope;
        this.storage = storage;
        this.outbox = outbox;
        this.maxBytes = maxSize.toBytes();
    }

    public record UploadResult(Document document, boolean created) {
    }

    public record Page(List<Document> items, String nextCursor) {
    }

    public record Download(Document document, InputStream content) {
    }

    public UploadResult upload(UUID ownerId, MultipartFile file) {
        if (file.isEmpty()) {
            throw new InvalidFileException("Arquivo vazio");
        }
        // O servidor (spring.servlet.multipart) já corta uploads grandes antes de chegar
        // aqui. Conferimos de novo porque essa configuração pode mudar ou ser contornada
        // (os testes com MockMvc, por exemplo, não passam por ela). Defesa em camadas.
        if (file.getSize() > maxBytes) {
            throw new FileTooLargeException(maxBytes);
        }
        checkIsPdf(file);
        String sha256 = sha256(file);

        // Mesmo arquivo enviado de novo pelo mesmo usuário: devolve o que já existe,
        // sem gastar storage nem (nas próximas etapas) processamento de IA.
        var existing = scope.run(ownerId, () -> documents.findByOwnerIdAndSha256(ownerId, sha256));
        if (existing.isPresent()) {
            return new UploadResult(existing.get(), false);
        }

        // O nome no storage é um UUID. O nome original vira só um metadado: usado como
        // caminho, um "../../etc/passwd" poderia escapar da pasta.
        UUID id = UUID.randomUUID();
        String key = "documents/" + id + ".pdf";
        Document doc = new Document(id, ownerId, safeFilename(file.getOriginalFilename()), key, sha256, file.getSize());

        try (InputStream in = file.getInputStream()) {
            storage.put(key, in, file.getSize(), "application/pdf");
        } catch (IOException e) {
            throw new IllegalStateException("Falha ao ler o upload", e);
        }

        try {
            // Documento e mensagem para a fila na MESMA transação (padrão outbox).
            Document saved = scope.run(ownerId, () -> {
                Document d = documents.saveAndFlush(doc);
                outbox.enqueue(new DocumentJob(d.getId(), ownerId));
                return d;
            });
            return new UploadResult(saved, true);
        } catch (DataIntegrityViolationException e) {
            // Dois envios iguais ao mesmo tempo: o índice único barrou o segundo.
            storage.delete(key);
            return new UploadResult(
                    scope.run(ownerId, () -> documents.findByOwnerIdAndSha256(ownerId, sha256)).orElseThrow(), false);
        } catch (RuntimeException e) {
            // Compensação: o banco falhou, então o arquivo enviado não pode ficar órfão.
            storage.delete(key);
            throw e;
        }
    }

    public Page list(UUID ownerId, String cursor, int limit) {
        int size = Math.clamp(limit, 1, MAX_PAGE_SIZE);
        // Busca um a mais para saber se existe próxima página sem fazer um COUNT.
        Limit fetch = Limit.of(size + 1);
        List<Document> rows = scope.run(ownerId, () -> {
            if (cursor == null || cursor.isBlank()) {
                return documents.firstPage(ownerId, fetch);
            }
            Cursor c = Cursor.decode(cursor);
            return documents.pageAfter(ownerId, c.createdAt(), c.id(), fetch);
        });
        if (rows.size() <= size) {
            return new Page(rows, null);
        }
        List<Document> page = rows.subList(0, size);
        Document last = page.getLast();
        return new Page(page, new Cursor(last.getCreatedAt(), last.getId()).encode());
    }

    public Document get(UUID ownerId, UUID id) {
        return scope.run(ownerId, () -> documents.findByIdAndOwnerId(id, ownerId))
                .orElseThrow(DocumentNotFoundException::new);
    }

    public Download download(UUID ownerId, UUID id) {
        Document doc = get(ownerId, id);
        return new Download(doc, storage.get(doc.getStorageKey()));
    }

    public void delete(UUID ownerId, UUID id) {
        Document doc = scope.run(ownerId, () -> {
            Document d = documents.findByIdAndOwnerId(id, ownerId).orElseThrow(DocumentNotFoundException::new);
            documents.delete(d);
            return d;
        });
        // Banco primeiro, storage depois: se o storage falhar, sobra um arquivo órfão
        // (que um job de limpeza pode apagar), e nunca um registro apontando para o nada.
        try {
            storage.delete(doc.getStorageKey());
        } catch (RuntimeException e) {
            log.warn("Arquivo órfão no storage, apagar depois: {}", doc.getStorageKey(), e);
        }
    }

    // ---------- validação ----------

    /**
     * Confere os primeiros bytes do arquivo (a "assinatura" do formato). O nome e o
     * Content-Type vêm do cliente e podem dizer qualquer coisa; o conteúdo não mente.
     */
    private static void checkIsPdf(MultipartFile file) {
        try (InputStream in = file.getInputStream()) {
            byte[] head = in.readNBytes(PDF_MAGIC.length);
            if (!Arrays.equals(head, PDF_MAGIC)) {
                throw new InvalidFileException("O arquivo não é um PDF");
            }
        } catch (IOException e) {
            throw new InvalidFileException("Não foi possível ler o arquivo");
        }
    }

    private static String sha256(MultipartFile file) {
        try (InputStream in = new DigestInputStream(file.getInputStream(), MessageDigest.getInstance("SHA-256"))) {
            in.transferTo(java.io.OutputStream.nullOutputStream());
            return HexFormat.of().formatHex(((DigestInputStream) in).getMessageDigest().digest());
        } catch (IOException | NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static String safeFilename(String original) {
        if (original == null) {
            return "documento.pdf";
        }
        // Fica só com o nome (sem pastas) e sem caracteres de controle.
        String name = original.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).replaceAll("\\p{Cntrl}", "").strip();
        if (name.isEmpty()) {
            return "documento.pdf";
        }
        return name.length() > 200 ? name.substring(0, 200) : name;
    }

    record Cursor(Instant createdAt, UUID id) {
        String encode() {
            String raw = createdAt.toString() + "|" + id;
            return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
        }

        static Cursor decode(String value) {
            try {
                String raw = new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8);
                String[] parts = raw.split("\\|", 2);
                return new Cursor(Instant.parse(parts[0]), UUID.fromString(parts[1]));
            } catch (RuntimeException e) {
                throw new InvalidFileException("Cursor inválido");
            }
        }
    }
}
