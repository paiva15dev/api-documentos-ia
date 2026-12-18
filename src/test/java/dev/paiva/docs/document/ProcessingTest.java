package dev.paiva.docs.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.io.ByteArrayOutputStream;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;

import com.jayway.jsonpath.JsonPath;

import dev.paiva.docs.IntegrationTest;
import dev.paiva.docs.queue.DocumentJob;
import dev.paiva.docs.queue.QueueNames;

class ProcessingTest extends IntegrationTest {

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    RabbitTemplate rabbit;

    @Autowired
    StringRedisTemplate redis;

    String token;

    @BeforeEach
    void usuario() throws Exception {
        redis.getConnectionFactory().getConnection().serverCommands().flushAll();
        String email = "p-" + UUID.randomUUID() + "@exemplo.com";
        String body = "{\"email\":\"" + email + "\",\"password\":\"uma-senha-bem-longa\"}";
        mvc.perform(post("/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content(body));
        token = JsonPath.read(mvc.perform(post("/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
    }

    @Test
    void pdfValidoViraProntoComNumeroDePaginas() throws Exception {
        String id = upload(pdfWithPages(3, null));

        Map<String, Object> doc = awaitFinalStatus(id);
        assertThat(doc.get("status")).isEqualTo("done");
        assertThat(doc.get("pages")).isEqualTo(3);

        // A mensagem passou pela outbox e foi marcada como enviada.
        Integer pendentes = jdbc.queryForObject(
                "select count(*) from outbox where sent_at is null and payload->>'documentId' = ?", Integer.class, id);
        assertThat(pendentes).isZero();
    }

    @Test
    void pdfComTextoRecebeResumoCategoriaETags() throws Exception {
        String id = upload(pdfWithText("Contrato de prestação de serviços",
                "A contratante paga mensalmente pelos serviços de manutenção.",
                "Os serviços de manutenção incluem visitas mensais."));

        Map<String, Object> doc = awaitFinalStatus(id);
        assertThat(doc.get("status")).isEqualTo("done");
        assertThat((String) doc.get("summary")).startsWith("Contrato de prestação de serviços");
        assertThat(doc.get("category")).isEqualTo("contrato");
        assertThat(doc.get("tags")).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.LIST)
                .contains("serviços", "manutenção");
        assertThat(doc.get("aiModel")).isEqualTo("fake");
    }

    @Test
    void pdfSemTextoEhTratadoComoEscaneado() throws Exception {
        String id = upload(pdfWithPages(1, null));

        Map<String, Object> doc = awaitFinalStatus(id);
        assertThat(doc.get("status")).isEqualTo("done");
        assertThat(doc.get("tags")).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.LIST)
                .containsExactly("escaneado");
    }

    @Test
    void pdfCorrompidoFalhaSemTentarDeNovo() throws Exception {
        String id = upload(("%PDF-1.7\nisto nao e um pdf de verdade " + UUID.randomUUID()).getBytes());

        Map<String, Object> doc = awaitFinalStatus(id);
        assertThat(doc.get("status")).isEqualTo("failed");
        assertThat((String) doc.get("error")).contains("corrompido");
        assertThat(attempts(id)).isEqualTo(1);
    }

    @Test
    void pdfComSenhaFalhaComMensagemClara() throws Exception {
        String id = upload(pdfWithPages(1, "senha-secreta"));

        Map<String, Object> doc = awaitFinalStatus(id);
        assertThat(doc.get("status")).isEqualTo("failed");
        assertThat((String) doc.get("error")).contains("senha");
    }

    @Test
    void mensagemDuplicadaNaoReprocessa() throws Exception {
        String id = upload(pdfWithPages(2, null));
        awaitFinalStatus(id);
        String owner = jdbc.queryForObject("select owner_id::text from documents where id = ?::uuid", String.class, id);
        Object processedAt = jdbc.queryForObject("select processed_at from documents where id = ?::uuid", Object.class, id);

        // Entrega "pelo menos uma vez": a mesma mensagem chega de novo.
        rabbit.convertAndSend(QueueNames.EXCHANGE, QueueNames.PROCESS_ROUTING_KEY,
                new DocumentJob(UUID.fromString(id), UUID.fromString(owner)));
        Thread.sleep(1500);

        assertThat(attempts(id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select processed_at from documents where id = ?::uuid", Object.class, id))
                .isEqualTo(processedAt);
    }

    @Test
    void erroTemporarioTentaVariasVezesEDepoisVaiParaDeadLetterQueue() throws Exception {
        // Um documento cujo arquivo sumiu do storage: o erro não é do PDF, então o worker
        // tenta de novo. Esgotadas as tentativas, a mensagem vai para a DLQ.
        String owner = JsonPath.read(mvc.perform(get("/v1/me").header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getContentAsString(), "$.id");
        UUID id = UUID.randomUUID();
        jdbc.update("insert into documents (id, owner_id, filename, storage_key, sha256, size_bytes) "
                + "values (?, ?::uuid, 'sumiu.pdf', 'documents/nao-existe.pdf', ?, 10)", id, owner, id.toString());
        rabbit.convertAndSend(QueueNames.EXCHANGE, QueueNames.PROCESS_ROUTING_KEY,
                new DocumentJob(id, UUID.fromString(owner)));

        Map<String, Object> doc = awaitFinalStatus(id.toString());
        assertThat(doc.get("status")).isEqualTo("failed");
        assertThat((String) doc.get("error")).contains("Tente enviar de novo");
        assertThat(attempts(id.toString())).isEqualTo(4);
    }

    // ---------- helpers ----------

    String upload(byte[] bytes) throws Exception {
        String body = mvc.perform(multipart("/v1/documents")
                .file(new MockMultipartFile("file", "doc.pdf", "application/pdf", bytes))
                .header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    Map<String, Object> awaitFinalStatus(String id) {
        return await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(200)).until(() -> {
            String body = mvc.perform(get("/v1/documents/" + id).header("Authorization", "Bearer " + token))
                    .andReturn().getResponse().getContentAsString();
            return JsonPath.<Map<String, Object>>read(body, "$");
        }, d -> "done".equals(d.get("status")) || "failed".equals(d.get("status")));
    }

    int attempts(String id) {
        return jdbc.queryForObject("select attempts from documents where id = ?::uuid", Integer.class, id);
    }

    static byte[] pdfWithText(String... lines) throws Exception {
        try (PDDocument pdf = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            var page = new PDPage();
            pdf.addPage(page);
            var font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            try (var cs = new PDPageContentStream(pdf, page)) {
                cs.beginText();
                cs.setFont(font, 12);
                cs.newLineAtOffset(50, 700);
                for (String line : lines) {
                    cs.showText(line);
                    cs.newLineAtOffset(0, -16);
                }
                cs.endText();
            }
            pdf.getDocumentInformation().setTitle(UUID.randomUUID().toString());
            pdf.save(out);
            return out.toByteArray();
        }
    }

    static byte[] pdfWithPages(int pages, String password) throws Exception {
        try (PDDocument pdf = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (int i = 0; i < pages; i++) {
                pdf.addPage(new PDPage());
            }
            // Metadado aleatório para cada teste gerar um arquivo diferente (dedupe por hash).
            pdf.getDocumentInformation().setTitle(UUID.randomUUID().toString());
            if (password != null) {
                var policy = new StandardProtectionPolicy("dono-" + password, password, new AccessPermission());
                policy.setEncryptionKeyLength(128);
                pdf.protect(policy);
            }
            pdf.save(out);
            return out.toByteArray();
        }
    }
}
