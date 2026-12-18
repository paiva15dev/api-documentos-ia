package dev.paiva.docs.document;

import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import dev.paiva.docs.ai.AiProperties;
import dev.paiva.docs.ai.AnalysisInput;
import dev.paiva.docs.ai.AnalysisRejectedException;
import dev.paiva.docs.ai.DocumentAnalyzer;
import dev.paiva.docs.document.PdfInspector.InvalidPdfException;
import dev.paiva.docs.document.PdfInspector.PdfContent;
import dev.paiva.docs.queue.DocumentJob;
import dev.paiva.docs.search.ChunkStore;
import dev.paiva.docs.search.Chunker;
import dev.paiva.docs.search.EmbeddingProvider;
import dev.paiva.docs.queue.QueueNames;
import dev.paiva.docs.storage.ObjectStorage;

/**
 * Consome a fila de processamento.
 *
 * Quantos documentos em paralelo: spring.rabbitmq.listener.simple.concurrency (threads
 * por instância) vezes o número de instâncias do worker. Prefetch 1 faz o RabbitMQ
 * entregar uma mensagem por vez a cada thread, então um worker ocupado não acumula
 * mensagens que outro, livre, poderia pegar.
 *
 * Erros:
 * - PDF inválido (corrompido, com senha) ou análise recusada pela IA: marca "failed" e
 *   confirma a mensagem. Tentar de novo não muda nada.
 * - Qualquer outro erro (storage fora do ar, banco lento): a exceção sobe, o Spring
 *   tenta de novo com espera crescente e, se todas falharem, a mensagem vai para a
 *   dead letter queue, onde deadLetter() marca o documento como "failed".
 */
@Component
@ConditionalOnProperty(name = "app.worker.enabled", havingValue = "true", matchIfMissing = true)
class DocumentWorker {

    private static final Logger log = LoggerFactory.getLogger(DocumentWorker.class);

    private final DocumentRepository documents;
    private final OwnerScope scope;
    private final ObjectStorage storage;
    private final PdfInspector inspector;
    private final DocumentAnalyzer analyzer;
    private final EmbeddingProvider embeddings;
    private final ChunkStore chunkStore;
    private final Chunker chunker = new Chunker(1000, 200);
    private final int maxTextChars;

    DocumentWorker(DocumentRepository documents, OwnerScope scope, ObjectStorage storage, PdfInspector inspector,
            DocumentAnalyzer analyzer, AiProperties ai, EmbeddingProvider embeddings, ChunkStore chunkStore) {
        this.embeddings = embeddings;
        this.chunkStore = chunkStore;
        this.documents = documents;
        this.scope = scope;
        this.storage = storage;
        this.inspector = inspector;
        this.analyzer = analyzer;
        this.maxTextChars = ai.maxTextChars();
    }

    @RabbitListener(queues = QueueNames.PROCESS)
    void process(DocumentJob job) {
        var id = job.documentId();
        var owner = job.ownerId();

        // Idempotência: só segue quem conseguir mudar o status para "processing".
        // Mensagem repetida de um documento já pronto, ou de um documento apagado,
        // é confirmada e ignorada.
        Document doc = scope.run(owner, () -> documents.claim(id, owner) == 1
                ? documents.findByIdAndOwnerId(id, owner).orElse(null)
                : null);
        if (doc == null) {
            log.info("Documento {} já processado ou apagado; ignorando mensagem", id);
            return;
        }
        String key = doc.getStorageKey();
        String filename = doc.getFilename();

        // Repare: a chamada à IA (lenta, segundos) fica FORA de qualquer transação. Segurar
        // uma conexão do pool durante a chamada esgotaria o pool com poucos workers.
        try {
            var pdf = inspector.read(storage.get(key));
            var analysis = analyzer.analyze(toInput(filename, pdf));

            // Busca: divide em trechos e gera os embeddings, também fora da transação.
            // PDF escaneado não tem texto extraído; indexamos o resumo da IA no lugar.
            var chunks = chunker.split(pdf.scanned() ? analysis.summary() : pdf.text());
            var vectors = embeddings.embedDocuments(chunks);

            // Resultado e trechos gravados na MESMA transação: ou o documento fica pronto
            // e buscável, ou nada muda e a fila tenta de novo.
            scope.run(owner, () -> {
                int updated = documents.markDone(id, owner, pdf.pages(), analysis.summary(),
                        analysis.category().name(), analysis.tags().toArray(String[]::new), analysis.model(),
                        Instant.now());
                if (updated == 1) {
                    chunkStore.replace(id, owner, chunks, vectors, embeddings.model());
                }
                return updated;
            });
            log.info("Documento {} processado: {} páginas, categoria {}", id, pdf.pages(), analysis.category());
        } catch (InvalidPdfException | AnalysisRejectedException e) {
            scope.run(owner, () -> documents.markFailed(id, owner, e.getMessage(), Instant.now()));
            log.info("Documento {} recusado: {}", id, e.getMessage());
        }
    }

    private AnalysisInput toInput(String filename, PdfContent pdf) {
        if (pdf.scanned()) {
            return new AnalysisInput.Pdf(filename, pdf.bytes());
        }
        // Não cortamos o texto em silêncio: um resumo de "metade do documento" pareceria
        // completo para o usuário. Grande demais vira erro explícito.
        if (pdf.text().length() > maxTextChars) {
            throw new InvalidPdfException("O documento tem texto demais para análise (limite de "
                    + maxTextChars + " caracteres)");
        }
        return new AnalysisInput.Text(filename, pdf.text());
    }

    @RabbitListener(queues = QueueNames.PROCESS_DLQ)
    void deadLetter(DocumentJob job) {
        log.error("Documento {} esgotou as tentativas e foi para a dead letter queue", job.documentId());
        scope.run(job.ownerId(), () -> documents.markFailed(job.documentId(), job.ownerId(),
                "Não foi possível processar o documento agora. Tente enviar de novo mais tarde.", Instant.now()));
    }
}
