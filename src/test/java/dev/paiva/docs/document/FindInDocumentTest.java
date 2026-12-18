package dev.paiva.docs.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayOutputStream;
import java.time.Duration;
import java.util.UUID;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;

import com.jayway.jsonpath.JsonPath;

import dev.paiva.docs.IntegrationTest;

/** Busca dentro de um PDF: contagem, página, anterior/próxima e isolamento. */
class FindInDocumentTest extends IntegrationTest {

    @Autowired
    JdbcTemplate jdbc;

    String token;
    String id;

    @BeforeEach
    void documento() throws Exception {
        token = newUser();
        id = uploadAndWait(token, pdf(
                new String[] { "Contrato de locacao.", "O aluguel vence no dia 5." },
                new String[] { "Sem a palavra nesta pagina." },
                new String[] { "Reajuste do ALUGUEL pelo IPCA.", "Multa de um aluguel extra." }));
    }

    @Test
    void contaAsOcorrenciasEDizAPagina() throws Exception {
        String r = find(token, "aluguel", 0);
        // Sem diferenciar maiúsculas: "aluguel" (pág. 1), "ALUGUEL" e "aluguel" (pág. 3).
        assertThat(JsonPath.<Integer>read(r, "$.total")).isEqualTo(3);
        assertThat(JsonPath.<Integer>read(r, "$.pages")).isEqualTo(3);
        assertThat(JsonPath.<Integer>read(r, "$.page")).isEqualTo(1);
        assertThat(JsonPath.<String>read(r, "$.snippet")).contains("O \u0002aluguel\u0003 vence");

        String segunda = find(token, "aluguel", 1);
        assertThat(JsonPath.<Integer>read(segunda, "$.page")).isEqualTo(3);
        assertThat(JsonPath.<String>read(segunda, "$.snippet")).contains("\u0002ALUGUEL\u0003 pelo IPCA");

        String terceira = find(token, "aluguel", 2);
        assertThat(JsonPath.<Integer>read(terceira, "$.page")).isEqualTo(3);
        assertThat(JsonPath.<String>read(terceira, "$.snippet")).contains("\u0002aluguel\u0003 extra");

        // Passou do fim, volta para a primeira; antes da primeira, vai para a última.
        assertThat(JsonPath.<Integer>read(find(token, "aluguel", 3), "$.index")).isZero();
        assertThat(JsonPath.<Integer>read(find(token, "aluguel", -1), "$.index")).isEqualTo(2);
    }

    @Test
    void ignoraAcentosNaBusca() throws Exception {
        assertThat(JsonPath.<Integer>read(find(token, "locação", 0), "$.total")).isEqualTo(1);
    }

    @Test
    void termoQueNaoExisteDevolveZero() throws Exception {
        String r = find(token, "fotossintese", 0);
        assertThat(JsonPath.<Integer>read(r, "$.total")).isZero();
        assertThat(JsonPath.<Boolean>read(r, "$.searchable")).isTrue();
        assertThat(JsonPath.<Object>read(r, "$.snippet")).isNull();
    }

    @Test
    void outroUsuarioNaoBuscaNoMeuDocumento() throws Exception {
        String outro = newUser();
        mvc.perform(get("/v1/documents/" + id + "/find").param("q", "aluguel").header("Authorization", "Bearer " + outro))
                .andExpect(status().isNotFound());
    }

    @Test
    void apagarODocumentoApagaOTextoDasPaginas() throws Exception {
        assertThat(pagesStored()).isEqualTo(3);
        mvc.perform(delete("/v1/documents/" + id).header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());
        assertThat(pagesStored()).isZero();
        mvc.perform(get("/v1/documents/" + id + "/find").param("q", "aluguel").header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
    }

    @Test
    void validaOTermo() throws Exception {
        mvc.perform(get("/v1/documents/" + id + "/find").param("q", "a").header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest());
    }

    // ---------- helpers ----------

    int pagesStored() {
        return jdbc.queryForObject("select count(*) from document_pages where document_id = ?::uuid", Integer.class, id);
    }

    String find(String token, String q, int index) throws Exception {
        return mvc.perform(get("/v1/documents/" + id + "/find").param("q", q).param("index", String.valueOf(index))
                .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    String newUser() throws Exception {
        String email = "f-" + UUID.randomUUID() + "@exemplo.com";
        String body = "{\"email\":\"" + email + "\",\"password\":\"uma-senha-bem-longa\"}";
        mvc.perform(post("/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content(body));
        return JsonPath.read(mvc.perform(post("/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
    }

    String uploadAndWait(String token, byte[] pdf) throws Exception {
        String body = mvc.perform(multipart("/v1/documents")
                .file(new MockMultipartFile("file", "doc.pdf", "application/pdf", pdf))
                .header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getContentAsString();
        String docId = JsonPath.read(body, "$.id");
        await().atMost(Duration.ofSeconds(30)).pollInterval(Duration.ofMillis(200)).until(() -> {
            String doc = mvc.perform(get("/v1/documents/" + docId).header("Authorization", "Bearer " + token))
                    .andReturn().getResponse().getContentAsString();
            return JsonPath.<String>read(doc, "$.status");
        }, s -> s.equals("done"));
        return docId;
    }

    /** Um PDF com uma página para cada array de linhas. */
    static byte[] pdf(String[]... pages) throws Exception {
        try (PDDocument pdf = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (String[] lines : pages) {
                var page = new PDPage();
                pdf.addPage(page);
                try (var cs = new PDPageContentStream(pdf, page)) {
                    cs.beginText();
                    cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                    cs.newLineAtOffset(50, 700);
                    for (String line : lines) {
                        cs.showText(line);
                        cs.newLineAtOffset(0, -16);
                    }
                    cs.endText();
                }
            }
            pdf.getDocumentInformation().setTitle(UUID.randomUUID().toString());
            pdf.save(out);
            return out.toByteArray();
        }
    }
}
