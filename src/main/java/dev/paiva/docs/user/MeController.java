package dev.paiva.docs.user;

import java.time.Instant;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/v1/me")
class MeController {

    private final UserRepository users;

    MeController(UserRepository users) {
        this.users = users;
    }

    record MeResponse(UUID id, String email, Instant createdAt) {
    }

    /**
     * O id do usuário vem SEMPRE do token validado, nunca de um parâmetro da URL
     * ou do corpo. É esse hábito que, na etapa 3, impede um usuário de ler os
     * documentos de outro trocando um id na requisição.
     */
    @GetMapping
    MeResponse me(@AuthenticationPrincipal Jwt jwt) {
        User user = users.findById(UUID.fromString(jwt.getSubject()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        return new MeResponse(user.getId(), user.getEmail(), user.getCreatedAt());
    }
}
