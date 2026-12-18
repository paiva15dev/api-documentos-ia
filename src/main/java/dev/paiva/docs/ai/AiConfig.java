package dev.paiva.docs.ai;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;

import dev.paiva.docs.common.HttpClients;

/**
 * Escolhe o provedor por configuração (AI_PROVIDER). A chave nunca fica no código nem
 * no application.yml: o SDK lê ANTHROPIC_API_KEY do ambiente. No Compose, só o worker
 * recebe essa variável, porque só ele chama a IA (menor privilégio).
 */
@Configuration
@EnableConfigurationProperties(AiProperties.class)
class AiConfig {

    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(name = "app.ai.provider", havingValue = "claude")
    AnthropicClient anthropicClient(AiProperties props) {
        return AnthropicOkHttpClient.builder()
                .fromEnv()
                .timeout(props.timeout())
                .maxRetries(2)
                .build();
    }

    @Bean
    @ConditionalOnProperty(name = "app.ai.provider", havingValue = "claude")
    DocumentAnalyzer claudeAnalyzer(AnthropicClient client, AiProperties props) {
        return new ClaudeDocumentAnalyzer(client, props);
    }

    @Bean
    @ConditionalOnProperty(name = "app.ai.provider", havingValue = "gemini")
    DocumentAnalyzer geminiAnalyzer(@Value("${app.ai.gemini.base-url}") String baseUrl,
            @Value("${app.ai.gemini.api-key:}") String apiKey,
            @Value("${app.ai.gemini.model}") String model,
            @Value("${app.ai.gemini.thinking-level:}") String thinkingLevel, AiProperties props) {
        return new GeminiDocumentAnalyzer(HttpClients.withTimeouts(props.timeout()), baseUrl, apiKey, model, thinkingLevel);
    }

    @Bean
    @ConditionalOnProperty(name = "app.ai.provider", havingValue = "fake", matchIfMissing = true)
    DocumentAnalyzer fakeAnalyzer() {
        return new FakeDocumentAnalyzer();
    }
}
