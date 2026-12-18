package dev.paiva.docs.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import com.jayway.jsonpath.JsonPath;

import dev.paiva.docs.IntegrationTest;

class DocumentTest extends IntegrationTest {

    @Autowired
    StringRedisTemplate redis;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate tx;

    String alice;
    String bob;

    @BeforeEach
    void usuarios() throws Exception {
        redis.getConnectionFactory().getConnection().serverCommands().flushAll();
        alice = token();
        bob = token();
    }

    // ---------- upload ----------

    @Test
    void enviaListaVeEBaixa() throws Exception {
        byte[] pdf = pdf("contrato de aluguel");
        String id = id(upload(alice, "contrato.pdf", pdf).andExpect(status().isAccepted())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.status").value("pending"))
                .andExpect(jsonPath("$.filename").value("contrato.pdf")));

        mvc.perform(get("/v1/documents").header("Authorization", bearer(alice)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(id));

        mvc.perform(get("/v1/documents/" + id + "/file").header("Authorization", bearer(alice)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/pdf"))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.startsWith("attachment")))
                .andExpect(content().bytes(pdf));
    }

    @Test
    void mesmoArquivoDuasVezesReaproveita() throws Exception {
        byte[] pdf = pdf("repetido");
        String first = id(upload(alice, "a.pdf", pdf).andExpect(status().isAccepted()));
        String second = id(upload(alice, "b.pdf", pdf).andExpect(status().isOk()));
        assertThat(second).isEqualTo(first);
    }

    @Test
    void recusaArquivoQueNaoEhPdfMesmoComNomeEContentTypeDePdf() throws Exception {
        byte[] html = "<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8);
        upload(alice, "falso.pdf", html).andExpect(status().isBadRequest());
    }

    @Test
    void recusaArquivoVazioEArquivoGrandeDemais() throws Exception {
        upload(alice, "vazio.pdf", new byte[0]).andExpect(status().isBadRequest());
        byte[] grande = new byte[21 * 1024 * 1024];
        System.arraycopy("%PDF-".getBytes(StandardCharsets.US_ASCII), 0, grande, 0, 5);
        upload(alice, "grande.pdf", grande).andExpect(status().isPayloadTooLarge());
    }

    @Test
    void nomeDoArquivoNaoViraCaminho() {
        assertThat(DocumentService.safeFilename("../../etc/passwd.pdf")).isEqualTo("passwd.pdf");
        assertThat(DocumentService.safeFilename("C:\\Users\\x\\nota.pdf")).isEqualTo("nota.pdf");
        assertThat(DocumentService.safeFilename("a\u0000b\n.pdf")).isEqualTo("ab.pdf");
    }

    @Test
    void semTokenNaoEnvia() throws Exception {
        mvc.perform(multipart("/v1/documents").file(new MockMultipartFile("file", "a.pdf", "application/pdf", pdf("x"))))
                .andExpect(status().isUnauthorized());
    }

    // ---------- IDOR: um usuário tentando acessar o documento de outro ----------

    @Test
    void bobNaoVeNaoBaixaENaoApagaODocumentoDaAlice() throws Exception {
        String id = id(upload(alice, "segredo.pdf", pdf("segredo da alice")));

        // Mesma resposta de um id que não existe: Bob não descobre nem que o documento existe.
        mvc.perform(get("/v1/documents/" + id).header("Authorization", bearer(bob))).andExpect(status().isNotFound());
        mvc.perform(get("/v1/documents/" + id + "/file").header("Authorization", bearer(bob)))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/v1/documents/" + id).header("Authorization", bearer(bob))).andExpect(status().isNotFound());
        mvc.perform(get("/v1/documents").header("Authorization", bearer(bob)))
                .andExpect(jsonPath("$.items.length()").value(0));

        // E o documento continua lá para a Alice.
        mvc.perform(get("/v1/documents/" + id).header("Authorization", bearer(alice))).andExpect(status().isOk());
    }

    @Test
    void mesmoArquivoEmContasDiferentesSaoDocumentosSeparados() throws Exception {
        byte[] pdf = pdf("compartilhado");
        String a = id(upload(alice, "x.pdf", pdf).andExpect(status().isAccepted()));
        String b = id(upload(bob, "x.pdf", pdf).andExpect(status().isAccepted()));
        assertThat(a).isNotEqualTo(b);
    }

    @Test
    void apagaDeVerdade() throws Exception {
        String id = id(upload(alice, "apagar.pdf", pdf("apagar")));
        mvc.perform(delete("/v1/documents/" + id).header("Authorization", bearer(alice))).andExpect(status().isNoContent());
        mvc.perform(get("/v1/documents/" + id).header("Authorization", bearer(alice))).andExpect(status().isNotFound());
    }

    // ---------- Row Level Security direto no banco ----------

    @Test
    void bancoNaoMostraNadaSemUsuarioDefinido() throws Exception {
        upload(alice, "rls.pdf", pdf("rls"));
        Integer semUsuario = tx.execute(s -> {
            jdbc.execute("SET LOCAL ROLE documentos_app");
            return jdbc.queryForObject("select count(*) from documents", Integer.class);
        });
        assertThat(semUsuario).isZero();
    }

    @Test
    void bancoBloqueiaQuerySemFiltroDeDono() throws Exception {
        // Simula um bug: uma query "esquece" o WHERE owner_id. O RLS segura mesmo assim.
        upload(alice, "da-alice.pdf", pdf("alice rls"));
        String bobId = JsonPath.read(mvc.perform(get("/v1/me").header("Authorization", bearer(bob)))
                .andReturn().getResponse().getContentAsString(), "$.id");
        Integer visiveisParaBob = tx.execute(s -> {
            jdbc.execute("SET LOCAL ROLE documentos_app");
            jdbc.queryForObject("select set_config('app.user_id', ?, true)", String.class, bobId);
            return jdbc.queryForObject("select count(*) from documents", Integer.class);
        });
        assertThat(visiveisParaBob).isZero();
    }

    @Test
    void bancoImpedeInserirDocumentoEmNomeDeOutro() throws Exception {
        String aliceId = JsonPath.read(mvc.perform(get("/v1/me").header("Authorization", bearer(alice)))
                .andReturn().getResponse().getContentAsString(), "$.id");
        String bobId = JsonPath.read(mvc.perform(get("/v1/me").header("Authorization", bearer(bob)))
                .andReturn().getResponse().getContentAsString(), "$.id");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
            jdbc.execute("SET LOCAL ROLE documentos_app");
            jdbc.queryForObject("select set_config('app.user_id', ?, true)", String.class, bobId);
            jdbc.update("insert into documents (id, owner_id, filename, storage_key, sha256, size_bytes) "
                    + "values (?, ?::uuid, 'x.pdf', 'k', 'h', 1)", UUID.randomUUID(), aliceId);
        })).hasMessageContaining("row-level security");
    }

    // ---------- paginação ----------

    @Test
    void paginaPorCursorSemRepetirNemPular() throws Exception {
        for (int i = 0; i < 5; i++) {
            upload(alice, "doc" + i + ".pdf", pdf("pagina " + i)).andExpect(status().isAccepted());
        }
        var ids = new java.util.HashSet<String>();
        String cursor = null;
        int pages = 0;
        do {
            var req = get("/v1/documents").param("limit", "2").header("Authorization", bearer(alice));
            if (cursor != null) {
                req.param("cursor", cursor);
            }
            String body = mvc.perform(req).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            java.util.List<String> page = JsonPath.read(body, "$.items[*].id");
            ids.addAll(page);
            cursor = JsonPath.read(body, "$.nextCursor");
            pages++;
        } while (cursor != null);
        assertThat(ids).hasSize(5);
        assertThat(pages).isEqualTo(3);
    }

    // ---------- helpers ----------

    static byte[] pdf(String text) {
        return ("%PDF-1.4\n% " + text + " " + UUID.randomUUID() + "\n%%EOF").getBytes(StandardCharsets.US_ASCII);
    }

    ResultActions upload(String token, String name, byte[] bytes) throws Exception {
        return mvc.perform(multipart("/v1/documents")
                .file(new MockMultipartFile("file", name, "application/pdf", bytes))
                .header("Authorization", bearer(token)));
    }

    static String id(ResultActions r) throws Exception {
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(), "$.id");
    }

    static String bearer(String token) {
        return "Bearer " + token;
    }

    String token() throws Exception {
        String email = "u-" + UUID.randomUUID() + "@exemplo.com";
        String body = "{\"email\":\"" + email + "\",\"password\":\"uma-senha-bem-longa\"}";
        mvc.perform(post("/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content(body));
        return JsonPath.read(mvc.perform(post("/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
    }
}
