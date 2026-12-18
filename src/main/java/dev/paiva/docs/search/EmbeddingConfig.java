package dev.paiva.docs.search;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
class EmbeddingConfig {

    @Bean
    @ConditionalOnProperty(name = "app.embeddings.provider", havingValue = "local", matchIfMissing = true)
    EmbeddingProvider localEmbeddings() {
        return new LocalEmbeddingProvider();
    }

    @Bean
    @ConditionalOnProperty(name = "app.embeddings.provider", havingValue = "voyage")
    EmbeddingProvider voyageEmbeddings(@Value("${app.embeddings.voyage-base-url}") String baseUrl,
            @Value("${app.embeddings.voyage-api-key:}") String apiKey) {
        return new VoyageEmbeddingProvider(RestClient.builder(), baseUrl, apiKey);
    }

    @Bean
    @ConditionalOnProperty(name = "app.embeddings.provider", havingValue = "gemini")
    EmbeddingProvider geminiEmbeddings(@Value("${app.ai.gemini.base-url}") String baseUrl,
            @Value("${app.ai.gemini.api-key:}") String apiKey) {
        return new GeminiEmbeddingProvider(RestClient.builder(), baseUrl, apiKey);
    }
}
