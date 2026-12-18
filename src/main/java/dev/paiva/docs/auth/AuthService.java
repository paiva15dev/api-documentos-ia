package dev.paiva.docs.auth;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import dev.paiva.docs.auth.AuthExceptions.EmailAlreadyUsedException;
import dev.paiva.docs.auth.AuthExceptions.InvalidCredentialsException;
import dev.paiva.docs.auth.AuthExceptions.InvalidRefreshTokenException;
import dev.paiva.docs.security.SecurityProperties;
import dev.paiva.docs.user.User;
import dev.paiva.docs.user.UserRepository;

/**
 * Repare que os métodos aqui NÃO são @Transactional como um todo. Calcular o Argon2
 * leva dezenas de milissegundos de CPU; se isso acontecesse com uma transação aberta,
 * cada login seguraria uma conexão do pool sem usar, e com muitos logins simultâneos
 * o pool esgotaria. Cada acesso ao banco abre e fecha a própria transação curta.
 */
@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwords;
    private final TokenService tokens;
    private final LoginRateLimiter rateLimiter;
    private final SecurityProperties props;
    private final String dummyHash;

    AuthService(UserRepository users, RefreshTokenRepository refreshTokens, PasswordEncoder passwords,
            TokenService tokens, LoginRateLimiter rateLimiter, SecurityProperties props) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.passwords = passwords;
        this.tokens = tokens;
        this.rateLimiter = rateLimiter;
        this.props = props;
        this.dummyHash = passwords.encode("senha-que-ninguem-usa");
    }

    public record TokenPair(String accessToken, String refreshToken, long expiresInSeconds) {
    }

    public User register(String email, String password) {
        String normalized = normalize(email);
        if (users.findByEmail(normalized).isPresent()) {
            throw new EmailAlreadyUsedException();
        }
        String hash = passwords.encode(password);
        try {
            return users.save(new User(normalized, hash));
        } catch (DataIntegrityViolationException e) {
            // Dois cadastros com o mesmo e-mail ao mesmo tempo: a checagem acima passa
            // para os dois, mas o índice único do banco barra o segundo.
            throw new EmailAlreadyUsedException();
        }
    }

    public TokenPair login(String email, String password, String ip) {
        String normalized = normalize(email);
        rateLimiter.checkIp(ip);
        rateLimiter.checkAccount(normalized);

        User user = users.findByEmail(normalized).orElse(null);
        // Mesmo sem usuário, calculamos um Argon2 contra um hash falso. Sem isso,
        // "e-mail não existe" responderia bem mais rápido que "senha errada", e
        // medindo o tempo daria para descobrir quais e-mails têm conta.
        String hash = user != null ? user.getPasswordHash() : dummyHash;
        boolean ok = passwords.matches(password, hash);

        if (user == null || !ok) {
            rateLimiter.recordFailure(normalized);
            throw new InvalidCredentialsException();
        }
        rateLimiter.reset(normalized);
        return issue(user.getId());
    }

    /**
     * Rotação: cada refresh token vale uma vez só. Ao usar, ele é revogado e um novo é
     * emitido. Se um token já revogado aparecer de novo, alguém copiou o token (ladrão
     * ou vítima, não dá para saber), então revogamos TODAS as sessões do usuário.
     */
    public TokenPair refresh(String rawToken) {
        Instant now = Instant.now();
        RefreshToken token = refreshTokens.findByTokenHash(TokenService.hash(rawToken))
                .orElseThrow(InvalidRefreshTokenException::new);

        if (token.isRevoked() || refreshTokens.revokeIfActive(token.getId(), now) == 0) {
            log.warn("Reuso de refresh token detectado; revogando todas as sessões do usuário {}", token.getUserId());
            refreshTokens.revokeAllForUser(token.getUserId(), now);
            throw new InvalidRefreshTokenException();
        }
        if (token.isExpired(now)) {
            throw new InvalidRefreshTokenException();
        }
        return issue(token.getUserId());
    }

    public void logout(String rawToken) {
        refreshTokens.findByTokenHash(TokenService.hash(rawToken))
                .ifPresent(t -> refreshTokens.revokeIfActive(t.getId(), Instant.now()));
    }

    private TokenPair issue(UUID userId) {
        Instant now = Instant.now();
        String refresh = tokens.newRefreshToken();
        refreshTokens.save(new RefreshToken(userId, TokenService.hash(refresh), now.plus(props.refreshTokenTtl())));
        return new TokenPair(tokens.accessToken(userId, now), refresh, props.accessTokenTtl().toSeconds());
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
