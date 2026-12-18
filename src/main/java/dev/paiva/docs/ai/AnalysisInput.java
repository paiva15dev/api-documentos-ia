package dev.paiva.docs.ai;

/**
 * Entrada da análise. Se o PDF tem texto, mandamos só o texto (mais barato e rápido).
 * Se é um PDF escaneado (imagens, quase sem texto), mandamos o próprio PDF e o modelo
 * lê as páginas como imagens.
 */
public sealed interface AnalysisInput {

    String filename();

    record Text(String filename, String text) implements AnalysisInput {
    }

    record Pdf(String filename, byte[] bytes) implements AnalysisInput {
    }
}
