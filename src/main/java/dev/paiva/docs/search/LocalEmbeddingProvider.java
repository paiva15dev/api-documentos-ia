package dev.paiva.docs.search;

import java.util.List;

import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.onnx.allminilml6v2q.AllMiniLmL6V2QuantizedEmbeddingModel;

/**
 * Modelo pequeno (~23 MB) rodando dentro da JVM via ONNX Runtime. Vantagens: sem chave,
 * sem custo por chamada e o texto não sai do servidor. Desvantagens: usa CPU e memória
 * do próprio processo e foi treinado principalmente em inglês, então em português
 * entende menos nuances. A busca por palavras (full-text) compensa parte disso.
 */
class LocalEmbeddingProvider implements EmbeddingProvider {

    static final String MODEL = "all-minilm-l6-v2-q";

    // Carregar o modelo leva ~1 s e ocupa memória: uma instância só, compartilhada.
    // O ONNX Runtime é thread-safe para inferência.
    private final AllMiniLmL6V2QuantizedEmbeddingModel model = new AllMiniLmL6V2QuantizedEmbeddingModel();

    @Override
    public String model() {
        return MODEL;
    }

    @Override
    public int dimensions() {
        return 384;
    }

    @Override
    public List<float[]> embedDocuments(List<String> texts) {
        var segments = texts.stream().map(TextSegment::from).toList();
        return model.embedAll(segments).content().stream().map(e -> e.vector()).toList();
    }

    @Override
    public float[] embedQuery(String text) {
        return model.embed(text).content().vector();
    }
}
