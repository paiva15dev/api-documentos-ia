package dev.paiva.docs.ai;

/**
 * Porta para o provedor de IA. O worker só conhece esta interface; trocar Claude por
 * outro provedor, ou pelo falso nos testes, não muda o resto do código.
 *
 * Contrato de erros:
 * - AnalysisRejectedException: permanente, o documento vira "failed".
 * - Qualquer outra exceção (rede, 429, 529): temporária, a fila tenta de novo.
 */
public interface DocumentAnalyzer {

    AnalysisResult analyze(AnalysisInput input);
}
