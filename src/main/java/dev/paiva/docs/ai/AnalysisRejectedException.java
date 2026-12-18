package dev.paiva.docs.ai;

/**
 * Falha permanente: tentar de novo não muda o resultado (o modelo recusou, a resposta
 * veio fora do esperado, o documento é grande demais). O worker marca o documento como
 * "failed" com a mensagem, que é mostrada ao usuário, então ela não pode ter detalhes
 * internos.
 */
public class AnalysisRejectedException extends RuntimeException {

    public AnalysisRejectedException(String message) {
        super(message);
    }

    public AnalysisRejectedException(String message, Throwable cause) {
        super(message, cause);
    }
}
