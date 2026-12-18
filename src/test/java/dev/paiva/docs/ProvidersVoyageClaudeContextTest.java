package dev.paiva.docs;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import dev.paiva.docs.ai.DocumentAnalyzer;
import dev.paiva.docs.search.EmbeddingProvider;

/** Mesmo teste de subida, com Claude e Voyage. */
@TestPropertySource(properties = {
        "app.ai.provider=claude",
        "app.embeddings.provider=voyage",
        "app.embeddings.voyage-api-key=chave-de-teste",
        "anthropic.api-key=chave-de-teste",
})
class ProvidersVoyageClaudeContextTest extends IntegrationTest {

    @Autowired
    DocumentAnalyzer analyzer;

    @Autowired
    EmbeddingProvider embeddings;

    @Test
    void sobeComClaudeEVoyage() {
        assertThat(analyzer.getClass().getSimpleName()).isEqualTo("ClaudeDocumentAnalyzer");
        assertThat(embeddings.model()).isEqualTo("voyage-4");
    }
}
