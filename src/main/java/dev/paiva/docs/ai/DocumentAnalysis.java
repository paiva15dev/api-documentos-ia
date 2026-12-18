package dev.paiva.docs.ai;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;

/**
 * O que o modelo devolve. Este record vira um JSON Schema enviado junto com a
 * requisição (saída estruturada): a API garante que a resposta segue o schema, então
 * não precisamos "caçar" JSON no meio de texto livre.
 */
public record DocumentAnalysis(
        @JsonPropertyDescription("Resumo do documento em português do Brasil, de 3 a 6 frases, só com fatos do documento.")
        String summary,
        @JsonPropertyDescription("A categoria que melhor descreve o documento.")
        Category category,
        @JsonPropertyDescription("De 1 a 5 palavras-chave curtas, em minúsculas, em português.")
        List<String> tags) {
}
