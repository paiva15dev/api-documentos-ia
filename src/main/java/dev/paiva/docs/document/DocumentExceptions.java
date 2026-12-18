package dev.paiva.docs.document;

public final class DocumentExceptions {

    private DocumentExceptions() {
    }

    /**
     * Usado tanto para "não existe" quanto para "existe, mas é de outra pessoa".
     * Responder 403 no segundo caso confirmaria para o atacante que aquele id existe.
     */
    public static class DocumentNotFoundException extends RuntimeException {
        DocumentNotFoundException() {
            super("Documento não encontrado");
        }
    }

    public static class InvalidFileException extends RuntimeException {
        InvalidFileException(String message) {
            super(message);
        }
    }

    public static class FileTooLargeException extends RuntimeException {
        FileTooLargeException(long maxBytes) {
            super("O arquivo passa do limite de " + (maxBytes / (1024 * 1024)) + " MB");
        }
    }
}
