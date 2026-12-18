package dev.paiva.docs.auth;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import dev.paiva.docs.auth.AuthService.TokenPair;
import dev.paiva.docs.user.User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/v1/auth")
class AuthController {

    private final AuthService auth;

    AuthController(AuthService auth) {
        this.auth = auth;
    }

    // Limite máximo de tamanho também é segurança: sem ele, alguém manda uma
    // "senha" de 10 MB e faz o servidor gastar CPU calculando o hash.
    record RegisterRequest(
            @NotBlank @Email @Size(max = 320) String email,
            @NotBlank @Size(min = 12, max = 128) String password) {
    }

    record LoginRequest(@NotBlank @Size(max = 320) String email, @NotBlank @Size(max = 128) String password) {
    }

    record RefreshRequest(@NotBlank @Size(max = 100) String refreshToken) {
    }

    record UserResponse(UUID id, String email) {
    }

    record TokenResponse(String accessToken, String refreshToken, String tokenType, long expiresIn) {
        static TokenResponse of(TokenPair p) {
            return new TokenResponse(p.accessToken(), p.refreshToken(), "Bearer", p.expiresInSeconds());
        }
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    UserResponse register(@Valid @RequestBody RegisterRequest req) {
        User user = auth.register(req.email(), req.password());
        return new UserResponse(user.getId(), user.getEmail());
    }

    @PostMapping("/login")
    TokenResponse login(@Valid @RequestBody LoginRequest req, HttpServletRequest http) {
        // Atrás de um proxy/balanceador, o IP real vem no X-Forwarded-For. Isso será
        // configurado no deploy (server.forward-headers-strategy); confiar nesse
        // cabeçalho sem um proxy confiável deixaria o atacante escolher o próprio IP.
        return TokenResponse.of(auth.login(req.email(), req.password(), http.getRemoteAddr()));
    }

    @PostMapping("/refresh")
    TokenResponse refresh(@Valid @RequestBody RefreshRequest req) {
        return TokenResponse.of(auth.refresh(req.refreshToken()));
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(@Valid @RequestBody RefreshRequest req) {
        auth.logout(req.refreshToken());
    }
}
