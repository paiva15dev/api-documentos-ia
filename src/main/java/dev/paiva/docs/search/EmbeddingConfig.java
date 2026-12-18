package dev.paiva.docs.search;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import dev.paiva.docs.common.HttpClients;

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
        return new VoyageEmbeddingProvider(HttpClients.withTimeouts(Duration.ofSeconds(60)), baseUrl, apiKey);
    }

    @Bean
    @ConditionalOnProperty(name = "app.embeddings.provider", havingValue = "gemini")
    EmbeddingProvider geminiEmbeddings(@Value("${app.ai.gemini.base-url}") String baseUrl,
            @Value("${app.ai.gemini.api-key:}") String apiKey) {
        return new GeminiEmbeddingProvider(HttpClients.withTimeouts(Duration.ofSeconds(60)), baseUrl, apiKey);
    }
}
