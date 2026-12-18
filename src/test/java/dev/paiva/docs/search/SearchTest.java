package dev.paiva.docs.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayOutputStream;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;

import com.jayway.jsonpath.JsonPath;

import dev.paiva.docs.IntegrationTest;

class SearchTest extends IntegrationTest {

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    StringRedisTemplate redis;

    String token;

    @BeforeEach
    void usuario() throws Exception {
        redis.getConnectionFactory().getConnection().serverCommands().flushAll();
        token = newUser();
    }

    @Test
    void achaODocumentoCertoPorPalavrasEPorSignificado() throws Exception {
        String contrato = uploadAndWait(token, "contrato.pdf",
                "Contrato de locação residencial entre locador e locatário.",
                "O aluguel mensal do apartamento é de R$ 2.300,00, reajustado pelo IPCA.",
                "O locatário paga multa de três aluguéis se sair antes do prazo.");
        String relatorio = uploadAndWait(token, "relatorio.pdf",
                "Relatório trimestral de vendas da empresa.",
                "As vendas no canal online cresceram 12% no terceiro trimestre.",
                "A região Nordeste liderou o crescimento de receita.");

        assertThat(firstHit(token, "IPCA")).isEqualTo(contrato);
        assertThat(firstHit(token, "multa por sair do apartamento")).isEqualTo(contrato);
        assertThat(firstHit(token, "crescimento das vendas")).isEqualTo(relatorio);

        // Quem contém a palavra vem marcado como "texto", com a palavra destacada.
        String ipca = search(token, "IPCA");
        assertThat(JsonPath.<String>read(ipca, "$.items[0].matchType")).isEqualTo("texto");
        assertThat(JsonPath.<String>read(ipca, "$.items[0].snippet")).contains("\u0002IPCA\u0003");
        // Só o contrato tem "IPCA": o relatório não pode aparecer como "parecido".
        assertThat(JsonPath.<List<?>>read(ipca, "$.items")).hasSize(1);
    }

    @Test
    void palavraQueNaoExisteNaoTrazResultado() throws Exception {
        uploadAndWait(token, "gabarito.pdf", "Gabarito da prova de matemática.", "1) A  2) C  3) B  4) D");

        // Antes, a parte semântica sempre devolvia "o trecho mais próximo", mesmo sem
        // nada a ver. Agora, sem a palavra e sem similaridade suficiente, a lista vem vazia.
        assertThat(JsonPath.<List<?>>read(search(token, "fotossíntese"), "$.items")).isEmpty();
        assertThat(JsonPath.<List<?>>read(search(token, "quarterly revenue growth"), "$.items")).isEmpty();
    }

    @Test
    void naoMostraTrechosDeOutroUsuario() throws Exception {
        uploadAndWait(token, "segredo.pdf", "Senha do cofre da empresa: abacaxi azul.");

        String outro = newUser();
        String body = search(outro, "senha do cofre");
        assertThat(JsonPath.<List<?>>read(body, "$.items")).isEmpty();
    }

    @Test
    void apagarDocumentoApagaOsTrechos() throws Exception {
        String id = uploadAndWait(token, "apagar.pdf", "Texto que precisa sumir junto com o documento.");
        assertThat(chunks(id)).isPositive();

        mvc.perform(delete("/v1/documents/" + id).header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());
        assertThat(chunks(id)).isZero();
    }

    @Test
    void validaAPergunta() throws Exception {
        mvc.perform(get("/v1/search").param("q", "  ").header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/v1/search").param("q", "x".repeat(301)).header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/v1/search").param("q", "contrato")).andExpect(status().isUnauthorized());
    }

    @Test
    void limitaBuscasPorMinuto() throws Exception {
        for (int i = 0; i < 30; i++) {
            mvc.perform(get("/v1/search").param("q", "teste " + i).header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk());
        }
        mvc.perform(get("/v1/search").param("q", "mais uma").header("Authorization", "Bearer " + token))
                .andExpect(status().isTooManyRequests());
    }

    // ---------- helpers ----------

    String newUser() throws Exception {
        String email = "s-" + UUID.randomUUID() + "@exemplo.com";
        String body = "{\"email\":\"" + email + "\",\"password\":\"uma-senha-bem-longa\"}";
        mvc.perform(post("/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content(body));
        return JsonPath.read(mvc.perform(post("/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
    }

    String search(String token, String q) throws Exception {
        return mvc.perform(get("/v1/search").param("q", q).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    String firstHit(String token, String q) throws Exception {
        return JsonPath.read(search(token, q), "$.items[0].documentId");
    }

    int chunks(String id) {
        return jdbc.queryForObject("select count(*) from document_chunks where document_id = ?::uuid", Integer.class,
                id);
    }

    String uploadAndWait(String token, String name, String... lines) throws Exception {
        String body = mvc.perform(multipart("/v1/documents")
                .file(new MockMultipartFile("file", name, "application/pdf", pdf(lines)))
                .header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$.id");
        await().atMost(Duration.ofSeconds(30)).pollInterval(Duration.ofMillis(200)).until(() -> {
            String doc = mvc.perform(get("/v1/documents/" + id).header("Authorization", "Bearer " + token))
                    .andReturn().getResponse().getContentAsString();
            return JsonPath.<String>read(doc, "$.status");
        }, s -> s.equals("done"));
        return id;
    }

    static byte[] pdf(String... lines) throws Exception {
        try (PDDocument pdf = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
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
            pdf.getDocumentInformation().setTitle(UUID.randomUUID().toString());
            pdf.save(out);
            return out.toByteArray();
        }
    }
}
