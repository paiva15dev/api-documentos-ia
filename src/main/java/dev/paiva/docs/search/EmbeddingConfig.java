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
    EmbeddingProvider voyageEmbeddings(RestClient.Builder builder,
            @Value("${app.embeddings.voyage-base-url}") String baseUrl,
            @Value("${app.embeddings.voyage-api-key:}") String apiKey) {
        return new VoyageEmbeddingProvider(builder, baseUrl, apiKey);
    }
}
