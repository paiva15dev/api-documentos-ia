package dev.paiva.docs;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import dev.paiva.docs.ai.DocumentAnalyzer;
import dev.paiva.docs.search.EmbeddingProvider;

/**
 * A aplicação sobe com os provedores externos configurados (sem chamar a rede).
 * Pega erros de configuração, como um bean que falta, que os testes unitários dos
 * adaptadores não pegam.
 */
@TestPropertySource(properties = {
        "app.ai.provider=gemini",
        "app.embeddings.provider=gemini",
        "app.ai.gemini.api-key=chave-de-teste",
})
class ProvidersContextTest extends IntegrationTest {

    @Autowired
    DocumentAnalyzer analyzer;

    @Autowired
    EmbeddingProvider embeddings;

    @Test
    void sobeComGemini() {
        assertThat(analyzer.getClass().getSimpleName()).isEqualTo("GeminiDocumentAnalyzer");
        assertThat(embeddings.model()).isEqualTo("gemini-embedding-001");
    }
}
