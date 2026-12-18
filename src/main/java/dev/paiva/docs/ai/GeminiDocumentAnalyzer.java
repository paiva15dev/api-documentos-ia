package dev.paiva.docs.ai;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.ObjectMapper;

/**
 * Resumo e classificação com o Gemini (Google), que tem cota gratuita: bom para testar
 * sem pagar. Atenção: no plano gratuito o Google pode usar o conteúdo enviado para
 * melhorar os produtos dele. Não envie documentos reais ou sensíveis nesse modo.
 *
 * Mesmas defesas do Claude: mesmo system prompt, documento entre tags como dado, sem
 * ferramentas, saída presa a um JSON Schema e validada.
 */
class GeminiDocumentAnalyzer implements DocumentAnalyzer {

    private static final Logger log = LoggerFactory.getLogger(GeminiDocumentAnalyzer.class);

    record Response(List<Candidate> candidates, PromptFeedback promptFeedback, String modelVersion) {
        record Candidate(Content content, String finishReason) {
        }

        record Content(List<Part> parts) {
        }

        record Part(String text) {
        }

        record PromptFeedback(String blockReason) {
        }
    }

    private final RestClient http;
    private final String thinkingLevel;
    private final String model;
    private final ObjectMapper json = new ObjectMapper();

    GeminiDocumentAnalyzer(RestClient.Builder builder, String baseUrl, String apiKey, String model) {
        this(builder, baseUrl, apiKey, model, null);
    }

    /**
     * @param thinkingLevel quanto o modelo "pensa" antes de responder (Gemini 3: minimal,
     *                      low, medium, high). Nulo ou vazio = padrão do modelo. Resumir e
     *                      classificar não exige raciocínio longo; "low" responde bem mais
     *                      rápido e gasta menos cota.
     */
    GeminiDocumentAnalyzer(RestClient.Builder builder, String baseUrl, String apiKey, String model,
            String thinkingLevel) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("Defina GEMINI_API_KEY para usar AI_PROVIDER=gemini");
        }
        if (!model.matches("[a-zA-Z0-9.-]+")) {
            throw new IllegalStateException("GEMINI_MODEL inválido: " + model);
        }
        if (thinkingLevel != null && !thinkingLevel.isBlank() && !thinkingLevel.matches("[a-z]+")) {
            throw new IllegalStateException("GEMINI_THINKING_LEVEL inválido: " + thinkingLevel);
        }
        this.thinkingLevel = thinkingLevel == null || thinkingLevel.isBlank() ? null : thinkingLevel;
        // A chave vai no cabeçalho, não na URL: URLs acabam em logs de proxy.
        this.http = builder.baseUrl(baseUrl).defaultHeader("x-goog-api-key", apiKey).build();
        this.model = model;
    }

    @Override
    public AnalysisResult analyze(AnalysisInput input) {
        String instruction = "Analise o documento \"" + ClaudeDocumentAnalyzer.sanitize(input.filename()) + "\".";
        List<Map<String, Object>> parts = new ArrayList<>();
        switch (input) {
            case AnalysisInput.Text text -> parts.add(Map.of("text", instruction
                    + "\n\n<document>\n" + ClaudeDocumentAnalyzer.escapeTags(text.text()) + "\n</document>"));
            case AnalysisInput.Pdf pdf -> {
                parts.add(Map.of("inlineData", Map.of("mimeType", "application/pdf",
                        "data", Base64.getEncoder().encodeToString(pdf.bytes()))));
                parts.add(Map.of("text", instruction + " O documento é o PDF acima (escaneado, sem texto extraível)."));
            }
        }
        Map<String, Object> generation = new java.util.LinkedHashMap<>();
        generation.put("responseMimeType", "application/json");
        generation.put("responseJsonSchema", schema());
        if (thinkingLevel != null) {
            generation.put("thinkingConfig", Map.of("thinkingLevel", thinkingLevel));
        }
        var body = Map.of(
                "systemInstruction", Map.of("parts", List.of(Map.of("text", ClaudeDocumentAnalyzer.SYSTEM_PROMPT))),
                "contents", List.of(Map.of("role", "user", "parts", parts)),
                "generationConfig", generation);

        Response response;
        try {
            response = http.post().uri("/v1beta/models/{model}:generateContent", model)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(Response.class);
        } catch (HttpClientErrorException e) {
            // 429 (cota) e 408 são temporários: sobem e a fila tenta de novo. Outros 4xx
            // (pedido inválido, chave errada) não se resolvem repetindo.
            HttpStatusCode s = e.getStatusCode();
            if (s.value() == 429 || s.value() == 408) {
                throw e;
            }
            log.warn("Gemini recusou a requisição: HTTP {}", s.value());
            throw new AnalysisRejectedException("O serviço de IA não aceitou este documento", e);
        }

        if (response == null) {
            throw new AnalysisRejectedException("O serviço de IA não devolveu uma análise");
        }
        if (response.promptFeedback() != null && response.promptFeedback().blockReason() != null) {
            throw new AnalysisRejectedException("O serviço de IA se recusou a analisar este documento");
        }
        var candidate = response.candidates() == null || response.candidates().isEmpty() ? null
                : response.candidates().getFirst();
        if (candidate == null) {
            throw new AnalysisRejectedException("O serviço de IA não devolveu uma análise");
        }
        if ("MAX_TOKENS".equals(candidate.finishReason())) {
            throw new AnalysisRejectedException("A análise ficou longa demais e foi interrompida");
        }
        if (candidate.finishReason() != null && !"STOP".equals(candidate.finishReason())) {
            throw new AnalysisRejectedException("O serviço de IA se recusou a analisar este documento");
        }
        String text = candidate.content() == null || candidate.content().parts() == null ? null
                : candidate.content().parts().stream().map(Response.Part::text)
                        .filter(t -> t != null).reduce("", String::concat);
        DocumentAnalysis analysis;
        try {
            analysis = json.readValue(text, DocumentAnalysis.class);
        } catch (RuntimeException e) {
            throw new AnalysisRejectedException("O serviço de IA devolveu uma análise inválida", e);
        }
        String used = response.modelVersion() != null ? response.modelVersion() : model;
        log.info("Análise concluída: modelo={}", used);
        return AnalysisValidator.validate(analysis, used.length() > 64 ? model : used);
    }

    static Map<String, Object> schema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "summary", Map.of("type", "string",
                                "description", "Resumo em português do Brasil, de 3 a 6 frases, só com fatos do documento."),
                        "category", Map.of("type", "string",
                                "enum", Arrays.stream(Category.values()).map(Enum::name).toList(),
                                "description", "A categoria que melhor descreve o documento."),
                        "tags", Map.of("type", "array", "maxItems", 5,
                                "items", Map.of("type", "string"),
                                "description", "De 1 a 5 palavras-chave curtas, em minúsculas, em português.")),
                "required", List.of("summary", "category", "tags"));
    }
}
