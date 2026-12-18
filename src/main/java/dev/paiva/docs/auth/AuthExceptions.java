package dev.paiva.docs.auth;

public final class AuthExceptions {

    private AuthExceptions() {
    }

    /**
     * Mesma mensagem para "e-mail não existe" e "senha errada": assim o login
     * não revela quais e-mails têm conta (enumeração de usuários).
     */
    public static class InvalidCredentialsException extends RuntimeException {
        InvalidCredentialsException() {
            super("Credenciais inválidas");
        }
    }

    public static class InvalidRefreshTokenException extends RuntimeException {
        InvalidRefreshTokenException() {
            super("Refresh token inválido");
        }
    }

    public static class EmailAlreadyUsedException extends RuntimeException {
        EmailAlreadyUsedException() {
            super("E-mail já cadastrado");
        }
    }
}
