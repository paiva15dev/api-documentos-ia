package dev.paiva.docs.ai;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * Valida e normaliza a saída do modelo antes de gravar. O schema já garante o formato,
 * mas não garante limites de tamanho nem conteúdo razoável. A saída de um modelo que
 * leu um documento do usuário é tão confiável quanto o documento: entrada não confiável.
 */
final class AnalysisValidator {

    static final int MAX_SUMMARY = 2000;
    static final int MAX_TAGS = 5;
    static final int MAX_TAG = 40;

    private AnalysisValidator() {
    }

    static AnalysisResult validate(DocumentAnalysis analysis, String model) {
        if (analysis == null || analysis.summary() == null || analysis.summary().isBlank()) {
            throw new AnalysisRejectedException("A análise veio vazia");
        }
        var summary = analysis.summary().strip();
        if (summary.length() > MAX_SUMMARY) {
            summary = summary.substring(0, MAX_SUMMARY - 1) + "…";
        }
        var category = analysis.category() == null ? Category.outro : analysis.category();
        var tags = new LinkedHashSet<String>();
        if (analysis.tags() != null) {
            for (var tag : analysis.tags()) {
                if (tag == null) {
                    continue;
                }
                var t = tag.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
                if (!t.isEmpty() && t.length() <= MAX_TAG) {
                    tags.add(t);
                }
                if (tags.size() == MAX_TAGS) {
                    break;
                }
            }
        }
        return new AnalysisResult(summary, category, List.copyOf(tags), model);
    }
}
