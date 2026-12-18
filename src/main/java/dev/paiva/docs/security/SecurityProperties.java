package dev.paiva.docs.security;

import java.time.Duration;
import java.util.Base64;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.security")
public record SecurityProperties(String jwtSecret, String issuer, Duration accessTokenTtl, Duration refreshTokenTtl) {

    private static final int MIN_KEY_BYTES = 32;

    public SecurityProperties {
        // Falhar ao subir é melhor do que rodar com uma chave fraca ou vazia.
        if (jwtSecret == null || jwtSecret.isBlank()) {
            throw new IllegalStateException("Defina JWT_SECRET (Base64, 32 bytes ou mais). Ex.: openssl rand -base64 48");
        }
        if (Base64.getDecoder().decode(jwtSecret).length < MIN_KEY_BYTES) {
            throw new IllegalStateException("JWT_SECRET precisa ter pelo menos 32 bytes (256 bits) depois de decodificado");
        }
    }

    public byte[] jwtKeyBytes() {
        return Base64.getDecoder().decode(jwtSecret);
    }
}
