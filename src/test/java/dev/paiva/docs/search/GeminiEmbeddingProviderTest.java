package dev.paiva.docs.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.ObjectMapper;

class GeminiEmbeddingProviderTest {

    HttpServer server;
    final List<String> bodies = new ArrayList<>();

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1beta/models/gemini-embedding-001:batchEmbedContents", ex -> {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            bodies.add(body);
            int n = new ObjectMapper().readTree(body).get("requests").size();
            var sb = new StringBuilder("{\"embeddings\":[");
            for (int i = 0; i < n; i++) {
                sb.append(i > 0 ? "," : "").append("{\"values\":[").append(i).append(".0");
                for (int d = 1; d < GeminiEmbeddingProvider.DIMENSIONS; d++) {
                    sb.append(",0.0");
                }
                sb.append("]}");
            }
            byte[] out = sb.append("]}").toString().getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void embuteEmLotesComTaskTypeEDimensao() {
        var p = new GeminiEmbeddingProvider(RestClient.builder(), "http://127.0.0.1:" + server.getAddress().getPort(), "k");
        var texts = new ArrayList<String>();
        for (int i = 0; i < 150; i++) {
            texts.add("trecho " + i);
        }
        var vectors = p.embedDocuments(texts);

        assertThat(vectors).hasSize(150);
        assertThat(vectors.get(99)[0]).isEqualTo(99f);
        assertThat(vectors.get(100)[0]).isEqualTo(0f);
        assertThat(bodies).hasSize(2);
        assertThat(bodies.getFirst()).contains("RETRIEVAL_DOCUMENT").contains("\"outputDimensionality\":768")
                .contains("models/gemini-embedding-001");

        p.embedQuery("aluguel");
        assertThat(bodies.getLast()).contains("RETRIEVAL_QUERY");
    }
}
