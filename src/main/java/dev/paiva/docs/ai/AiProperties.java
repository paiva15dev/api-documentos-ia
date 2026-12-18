package dev.paiva.docs.ai;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param provider     "claude" (API da Anthropic) ou "fake" (sem rede, para testes e
 *                     para rodar sem chave)
 * @param model        modelo do Claude
 * @param effort       quanto o modelo pensa antes de responder: low, medium, high...
 *                     Mais esforço, mais qualidade e mais custo/latência.
 * @param maxTokens    teto da resposta (inclui o raciocínio do modelo)
 * @param maxTextChars acima disso o documento é recusado, em vez de cortado em silêncio
 * @param timeout      tempo máximo de uma chamada
 */
@ConfigurationProperties("app.ai")
public record AiProperties(String provider, String model, String effort, long maxTokens, int maxTextChars,
        Duration timeout) {
}
