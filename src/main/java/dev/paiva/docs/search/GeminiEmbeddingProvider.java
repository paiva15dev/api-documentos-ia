package dev.paiva.docs.search;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

/**
 * Embeddings do Gemini (Google). Multilíngue e com cota gratuita: boa opção para testar
 * a busca semântica em português sem pagar. Mesmo aviso do analisador: no plano
 * gratuito, o Google pode usar o texto enviado; não use com documentos reais.
 *
 * O modelo gera 3072 dimensões, mas pedimos 768: o índice HNSW do pgvector aceita no
 * máximo 2000, e 768 ocupa 4x menos espaço com pouca perda de qualidade.
 */
class GeminiEmbeddingProvider implements EmbeddingProvider {

    static final String MODEL = "gemini-embedding-001";
    static final int DIMENSIONS = 768;
    /** A API aceita até 100 textos por lote. */
    static final int BATCH = 100;

    record BatchResponse(List<Embedding> embeddings) {
    }

    record Embedding(float[] values) {
    }

    private final RestClient http;

    GeminiEmbeddingProvider(RestClient.Builder builder, String baseUrl, String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("Defina GEMINI_API_KEY para usar EMBEDDINGS_PROVIDER=gemini");
        }
        this.http = builder.baseUrl(baseUrl).defaultHeader("x-goog-api-key", apiKey).build();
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
        return 0.7;
    }

    @Override
    public int dimensions() {
        return DIMENSIONS;
    }

    @Override
    public List<float[]> embedDocuments(List<String> texts) {
        var out = new ArrayList<float[]>(texts.size());
        for (int i = 0; i < texts.size(); i += BATCH) {
            out.addAll(call(texts.subList(i, Math.min(texts.size(), i + BATCH)), "RETRIEVAL_DOCUMENT"));
        }
        return out;
    }

    @Override
    public float[] embedQuery(String text) {
        return call(List.of(text), "RETRIEVAL_QUERY").getFirst();
    }

    private List<float[]> call(List<String> texts, String taskType) {
        var requests = texts.stream().map(t -> Map.of(
                "model", "models/" + MODEL,
                "content", Map.of("parts", List.of(Map.of("text", t))),
                "embedContentConfig", Map.of("taskType", taskType, "outputDimensionality", DIMENSIONS)))
                .toList();
        var response = http.post().uri("/v1beta/models/{model}:batchEmbedContents", MODEL)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("requests", requests))
                .retrieve()
                .body(BatchResponse.class);
        if (response == null || response.embeddings() == null || response.embeddings().size() != texts.size()) {
            throw new IllegalStateException("Resposta inesperada do Gemini");
        }
        var vectors = response.embeddings().stream().map(Embedding::values).toList();
        if (vectors.stream().anyMatch(v -> v == null || v.length != DIMENSIONS)) {
            throw new IllegalStateException("Embedding do Gemini com dimensão inesperada");
        }
        return vectors;
    }
}
