package dev.paiva.docs.search;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

/**
 * Embeddings da Voyage AI (recomendada pela Anthropic, que não tem API de embeddings
 * própria). Melhor em português que o modelo local, mas cobra por token e o texto vai
 * para mais um terceiro.
 *
 * Erros HTTP (429, 5xx) sobem como exceção: no worker, a fila tenta de novo; na busca,
 * o usuário recebe um erro e tenta depois.
 */
class VoyageEmbeddingProvider implements EmbeddingProvider {

    static final String MODEL = "voyage-4";
    static final int DIMENSIONS = 1024;
    /** Textos por requisição. A API aceita mais, mas lotes menores falham menos. */
    static final int BATCH = 64;

    record EmbeddingResponse(List<Item> data) {
        record Item(int index, float[] embedding) {
        }
    }

    private final RestClient http;

    VoyageEmbeddingProvider(RestClient.Builder builder, String baseUrl, String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("Defina VOYAGE_API_KEY para usar EMBEDDINGS_PROVIDER=voyage");
        }
        this.http = builder.baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                .build();
    }

    @Override
    public String model() {
        return MODEL;
    }

    /**
     * Estimativa inicial; ajuste com SEARCH_MIN_SIMILARITY olhando resultados reais.
     */
    @Override
    public double minSimilarity() {
        return 0.45;
    }

    @Override
    public int dimensions() {
        return DIMENSIONS;
    }

    @Override
    public List<float[]> embedDocuments(List<String> texts) {
        var out = new ArrayList<float[]>(texts.size());
        for (int i = 0; i < texts.size(); i += BATCH) {
            out.addAll(call(texts.subList(i, Math.min(texts.size(), i + BATCH)), "document"));
        }
        return out;
    }

    @Override
    public float[] embedQuery(String text) {
        return call(List.of(text), "query").getFirst();
    }

    private List<float[]> call(List<String> input, String inputType) {
        var response = http.post().uri("/v1/embeddings")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("input", input, "model", MODEL, "input_type", inputType,
                        "output_dimension", DIMENSIONS))
                .retrieve()
                .body(EmbeddingResponse.class);
        if (response == null || response.data() == null || response.data().size() != input.size()) {
            throw new IllegalStateException("Resposta inesperada da Voyage AI");
        }
        return response.data().stream()
                .sorted(Comparator.comparingInt(EmbeddingResponse.Item::index))
                .map(EmbeddingResponse.Item::embedding)
                .toList();
    }
}
