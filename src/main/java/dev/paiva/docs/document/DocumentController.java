package dev.paiva.docs.document;

import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.http.ContentDisposition;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

/**
 * O dono vem SEMPRE do token (jwt.getSubject()), nunca da URL ou do corpo. O id do
 * documento na URL só diz QUAL documento; QUEM pede é o token que decide.
 */
@RestController
@RequestMapping("/v1/documents")
class DocumentController {

    private final DocumentService service;
    private final PageFinder finder;

    DocumentController(DocumentService service, PageFinder finder) {
        this.service = service;
        this.finder = finder;
    }

    record DocumentResponse(UUID id, String filename, long sizeBytes, String status, String error, Integer pages,
            String summary, String category, List<String> tags, String aiModel, Instant createdAt,
            Instant processedAt) {
        static DocumentResponse of(Document d) {
            return new DocumentResponse(d.getId(), d.getFilename(), d.getSizeBytes(), d.getStatus(), d.getError(),
                    d.getPages(), d.getSummary(), d.getCategory(), d.getTags(), d.getAiModel(), d.getCreatedAt(),
                    d.getProcessedAt());
        }
    }

    record PageResponse(List<DocumentResponse> items, String nextCursor) {
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<DocumentResponse> upload(@AuthenticationPrincipal Jwt jwt, @RequestParam("file") MultipartFile file) {
        var result = service.upload(owner(jwt), file);
        var body = DocumentResponse.of(result.document());
        if (!result.created()) {
            return ResponseEntity.ok(body);
        }
        // 202 Accepted: "recebi, mas ainda não terminei". O processamento continua em
        // segundo plano e o cliente acompanha o status em Location.
        return ResponseEntity.accepted().location(URI.create("/v1/documents/" + body.id())).body(body);
    }

    @GetMapping
    PageResponse list(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "20") int limit) {
        var page = service.list(owner(jwt), cursor, limit);
        return new PageResponse(page.items().stream().map(DocumentResponse::of).toList(), page.nextCursor());
    }

    @GetMapping("/{id}")
    DocumentResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return DocumentResponse.of(service.get(owner(jwt), id));
    }

    /**
     * O arquivo passa pela API (streaming, sem carregar na memória), e a API confere o
     * dono antes. Em escala maior, o comum é devolver uma URL assinada do storage
     * válida por poucos minutos, para o download não ocupar a API.
     */
    @GetMapping("/{id}/file")
    ResponseEntity<StreamingResponseBody> file(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        var download = service.download(owner(jwt), id);
        Document doc = download.document();
        StreamingResponseBody body = out -> {
            try (InputStream in = download.content()) {
                in.transferTo(out);
            }
        };
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .contentLength(doc.getSizeBytes())
                // attachment: o navegador baixa em vez de abrir dentro do nosso site.
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(doc.getFilename(), StandardCharsets.UTF_8).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .body(body);
    }

    /**
     * Busca dentro de um PDF: total de ocorrências e a ocorrência número index (a partir
     * de 0), com a página e um trecho em volta. O front chama de novo com index + 1 para
     * a próxima; passar do fim volta ao começo.
     */
    @GetMapping("/{id}/find")
    PageFinder.Occurrence find(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
            @RequestParam @NotBlank @Size(min = 2, max = 100) String q,
            @RequestParam(defaultValue = "0") @Min(-100000) @Max(100000) int index) {
        return finder.find(owner(jwt), id, q, index);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        service.delete(owner(jwt), id);
    }

    private static UUID owner(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
