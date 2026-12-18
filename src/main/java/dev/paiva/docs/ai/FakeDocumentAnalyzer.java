package dev.paiva.docs.ai;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Provedor falso: sem rede, sem custo, determinístico. Usado nos testes e para rodar o
 * projeto sem chave de API. Faz uma "análise" simples por palavras, só para o fluxo
 * inteiro (fila, banco, front) funcionar igual.
 */
class FakeDocumentAnalyzer implements DocumentAnalyzer {

    static final String MODEL = "fake";

    @Override
    public AnalysisResult analyze(AnalysisInput input) {
        return switch (input) {
            case AnalysisInput.Pdf pdf -> AnalysisValidator.validate(new DocumentAnalysis(
                    "PDF escaneado, sem texto extraível. Configure o Claude para analisar o conteúdo das imagens.",
                    Category.outro, java.util.List.of("escaneado")), MODEL);
            case AnalysisInput.Text text -> analyzeText(text.text());
        };
    }

    private AnalysisResult analyzeText(String text) {
        var normalized = text.strip().replaceAll("\\s+", " ");
        var summary = normalized.length() <= 300 ? normalized : normalized.substring(0, 300) + "…";
        var lower = normalized.toLowerCase(Locale.ROOT);
        Category category = Category.outro;
        if (lower.contains("contrato") || lower.contains("contratante")) {
            category = Category.contrato;
        } else if (lower.contains("nota fiscal")) {
            category = Category.nota_fiscal;
        } else if (lower.contains("relatório") || lower.contains("relatorio")) {
            category = Category.relatorio;
        }
        Map<String, Long> counts = Arrays.stream(lower.split("[^\\p{L}]+"))
                .filter(w -> w.length() >= 5)
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
        var tags = counts.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .limit(3)
                .map(Map.Entry::getKey)
                .toList();
        return AnalysisValidator.validate(new DocumentAnalysis(summary, category, tags), MODEL);
    }

}
