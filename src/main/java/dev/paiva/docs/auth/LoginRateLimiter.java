package dev.paiva.docs.auth;

import java.time.Duration;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * Limita tentativas de login usando contadores no Redis.
 *
 * Por que Redis e não um Map na memória? Com várias réplicas da API, cada uma teria o
 * seu próprio contador e o atacante ganharia N vezes mais tentativas. O Redis é
 * compartilhado por todas as réplicas.
 *
 * Duas regras:
 * - por IP: freia robôs testando muitas contas;
 * - por conta: freia força bruta numa conta só, mesmo vinda de muitos IPs.
 */
@Component
@EnableConfigurationProperties(LoginRateLimiter.Props.class)
class LoginRateLimiter {

    @ConfigurationProperties("app.rate-limit")
    record Props(boolean enabled, int loginPerIp, int loginFailuresPerAccount, Duration window) {
    }

    private static final Logger log = LoggerFactory.getLogger(LoginRateLimiter.class);

    /**
     * INCR e EXPIRE num script Lua rodam de forma atômica no Redis. Feitos em dois
     * comandos separados, uma queda entre eles deixaria uma chave sem expiração,
     * bloqueando o usuário para sempre. Devolve {contagem, ms até expirar}.
     */
    private static final RedisScript<List> INCREMENT = RedisScript.of("""
            local n = redis.call('INCR', KEYS[1])
            if n == 1 then redis.call('PEXPIRE', KEYS[1], ARGV[1]) end
            return {n, redis.call('PTTL', KEYS[1])}
            """, List.class);

    private final StringRedisTemplate redis;
    private final Props props;

    LoginRateLimiter(StringRedisTemplate redis, Props props) {
        this.redis = redis;
        this.props = props;
    }

    void checkIp(String ip) {
        guard(() -> {
            List<?> r = redis.execute(INCREMENT, List.of("login:ip:" + ip), String.valueOf(props.window().toMillis()));
            long count = ((Number) r.get(0)).longValue();
            if (count > props.loginPerIp()) {
                throw new TooManyAttemptsException(Duration.ofMillis(((Number) r.get(1)).longValue()));
            }
        });
    }

    void checkAccount(String email) {
        guard(() -> {
            String key = accountKey(email);
            String value = redis.opsForValue().get(key);
            if (value != null && Long.parseLong(value) >= props.loginFailuresPerAccount()) {
                Long ttl = redis.getExpire(key);
                throw new TooManyAttemptsException(Duration.ofSeconds(ttl == null || ttl < 0 ? 1 : ttl));
            }
        });
    }

    void recordFailure(String email) {
        guard(() -> redis.execute(INCREMENT, List.of(accountKey(email)), String.valueOf(props.window().toMillis())));
    }

    void reset(String email) {
        guard(() -> redis.delete(accountKey(email)));
    }

    // O e-mail vira hash na chave: o Redis não precisa guardar dado pessoal.
    private static String accountKey(String email) {
        return "login:fail:" + TokenService.hash(email);
    }

    /**
     * Se o Redis cair, o login continua funcionando sem limite (fail-open) e o erro
     * vai para o log. É uma escolha consciente: preferimos disponibilidade a bloquear
     * todo mundo. Para dados mais sensíveis, o certo seria fail-closed (negar).
     */
    private void guard(Runnable action) {
        // Desligado (padrão no ambiente local): não conta nem bloqueia nada.
        if (!props.enabled()) {
            return;
        }
        try {
            action.run();
        } catch (TooManyAttemptsException e) {
            throw e;
        } catch (RuntimeException e) {
            log.warn("Rate limit indisponível, seguindo sem limite: {}", e.getMessage());
        }
    }
}
