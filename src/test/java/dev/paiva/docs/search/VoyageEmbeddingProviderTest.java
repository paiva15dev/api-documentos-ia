package dev.paiva.docs.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import com.sun.net.httpserver.HttpServer;

/** Contra um servidor HTTP falso: confere o pedido e a montagem da resposta. */
class VoyageEmbeddingProviderTest {

    HttpServer server;
    final List<String> bodies = new ArrayList<>();
    volatile String auth;
    volatile int status = 200;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/embeddings", ex -> {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            bodies.add(body);
            auth = ex.getRequestHeaders().getFirst("Authorization");
            int n = new tools.jackson.databind.ObjectMapper().readTree(body).get("input").size();
            var sb = new StringBuilder("{\"data\":[");
            // Devolve fora de ordem de propósito: o cliente precisa ordenar por index.
            for (int i = n - 1; i >= 0; i--) {
                sb.append("{\"index\":").append(i).append(",\"embedding\":[").append(i).append(".0,0.5]}");
                if (i > 0) {
                    sb.append(',');
                }
            }
            byte[] out = (status == 200 ? sb.append("]}").toString() : "{\"detail\":\"rate limit\"}")
                    .getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(status, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    VoyageEmbeddingProvider provider() {
        return new VoyageEmbeddingProvider(RestClient.builder(), "http://127.0.0.1:" + server.getAddress().getPort(),
                "chave-teste");
    }

    @Test
    void embuteDocumentosEmLotesNaOrdemCerta() {
        var texts = new ArrayList<String>();
        for (int i = 0; i < 70; i++) {
            texts.add("trecho " + i);
        }
        var vectors = provider().embedDocuments(texts);

        assertThat(vectors).hasSize(70);
        assertThat(vectors.get(0)[0]).isEqualTo(0f);
        assertThat(vectors.get(63)[0]).isEqualTo(63f);
        assertThat(vectors.get(64)[0]).isEqualTo(0f); // segundo lote recomeça o index
        assertThat(bodies).hasSize(2);
        assertThat(bodies.getFirst()).contains("\"input_type\":\"document\"").contains("\"model\":\"voyage-4\"")
                .contains("\"output_dimension\":1024");
        assertThat(auth).isEqualTo("Bearer chave-teste");
    }

    @Test
    void perguntaUsaInputTypeQuery() {
        provider().embedQuery("multa por atraso");
        assertThat(bodies.getFirst()).contains("\"input_type\":\"query\"");
    }

    @Test
    void erroHttpSobeComoExcecao() {
        status = 429;
        assertThatThrownBy(() -> provider().embedQuery("x")).isInstanceOf(RuntimeException.class);
    }

    @Test
    void semChaveNaoSobe() {
        assertThatThrownBy(() -> new VoyageEmbeddingProvider(RestClient.builder(), "http://x", " "))
                .hasMessageContaining("VOYAGE_API_KEY");
    }
}
