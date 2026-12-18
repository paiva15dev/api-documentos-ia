package dev.paiva.docs.ai;

import java.util.List;

/** Análise já validada e normalizada, pronta para gravar. */
public record AnalysisResult(String summary, Category category, List<String> tags, String model) {
}
