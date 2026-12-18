package dev.paiva.docs.auth;

import java.time.Duration;
import java.util.UUID;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import dev.paiva.docs.auth.AuthExceptions.InvalidRefreshTokenException;
import dev.paiva.docs.auth.AuthService.TokenPair;
import dev.paiva.docs.security.SecurityProperties;
import dev.paiva.docs.user.User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * O refresh token vai num cookie httpOnly, e não no corpo da resposta.
 *
 * Por quê: se ele ficasse no localStorage do navegador, qualquer script injetado na
 * página (XSS) poderia lê-lo e manter a conta da vítima aberta por 30 dias. Um cookie
 * httpOnly não é visível para JavaScript nenhum. O access token, que dura só 15 min,
 * fica apenas na memória do front.
 *
 * - Secure: só trafega por HTTPS (navegadores aceitam também http://localhost).
 * - SameSite=Strict: o navegador não envia o cookie em requisições vindas de outro
 *   site, o que bloqueia CSRF contra /refresh e /logout.
 * - Path=/v1/auth: o cookie só vai para as rotas de autenticação, não para todas.
 */
@RestController
@RequestMapping("/v1/auth")
class AuthController {

    static final String REFRESH_COOKIE = "refresh_token";

    private final AuthService auth;
    private final Duration refreshTtl;

    AuthController(AuthService auth, SecurityProperties props) {
        this.auth = auth;
        this.refreshTtl = props.refreshTokenTtl();
    }

    // Limite máximo de tamanho também é segurança: sem ele, alguém manda uma
    // "senha" de 10 MB e faz o servidor gastar CPU calculando o hash.
    record RegisterRequest(
            @NotBlank @Email @Size(max = 320) String email,
            @NotBlank @Size(min = 12, max = 128) String password) {
    }

    record LoginRequest(@NotBlank @Size(max = 320) String email, @NotBlank @Size(max = 128) String password) {
    }

    record UserResponse(UUID id, String email) {
    }

    record TokenResponse(String accessToken, String tokenType, long expiresIn) {
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    UserResponse register(@Valid @RequestBody RegisterRequest req) {
        User user = auth.register(req.email(), req.password());
        return new UserResponse(user.getId(), user.getEmail());
    }

    @PostMapping("/login")
    TokenResponse login(@Valid @RequestBody LoginRequest req, HttpServletRequest http, HttpServletResponse res) {
        // Atrás do nginx, getRemoteAddr() já devolve o IP real do cliente, porque
        // server.forward-headers-strategy=native lê o X-Forwarded-For que o nginx
        // preenche. Sem proxy confiável na frente, essa opção fica desligada.
        return respond(auth.login(req.email(), req.password(), http.getRemoteAddr()), res);
    }

    @PostMapping("/refresh")
    TokenResponse refresh(@CookieValue(name = REFRESH_COOKIE, required = false) String token, HttpServletResponse res) {
        if (token == null || token.length() > 100) {
            throw new InvalidRefreshTokenException();
        }
        try {
            return respond(auth.refresh(token), res);
        } catch (InvalidRefreshTokenException e) {
            clearCookie(res);
            throw e;
        }
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(@CookieValue(name = REFRESH_COOKIE, required = false) String token, HttpServletResponse res) {
        if (token != null && token.length() <= 100) {
            auth.logout(token);
        }
        clearCookie(res);
    }

    private TokenResponse respond(TokenPair pair, HttpServletResponse res) {
        res.addHeader(HttpHeaders.SET_COOKIE, cookie(pair.refreshToken(), refreshTtl).toString());
        return new TokenResponse(pair.accessToken(), "Bearer", pair.expiresInSeconds());
    }

    private void clearCookie(HttpServletResponse res) {
        res.addHeader(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString());
    }

    private static ResponseCookie cookie(String value, Duration maxAge) {
        return ResponseCookie.from(REFRESH_COOKIE, value)
                .httpOnly(true)
                .secure(true)
                .sameSite("Strict")
                .path("/v1/auth")
                .maxAge(maxAge)
                .build();
    }
}
