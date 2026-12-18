package dev.paiva.docs.search;

import java.util.List;

/**
 * Transforma texto em vetores (embeddings). Textos com significado parecido viram
 * vetores próximos, mesmo sem palavras em comum: "aluguel" fica perto de "locação".
 *
 * Documentos e perguntas são embutidos separadamente porque alguns modelos (como os da
 * Voyage) tratam os dois de forma diferente para melhorar a busca.
 */
public interface EmbeddingProvider {

    /** Nome gravado junto com cada vetor. Vetores de modelos diferentes não se comparam. */
    String model();

    int dimensions();

    List<float[]> embedDocuments(List<String> texts);

    float[] embedQuery(String text);
}
