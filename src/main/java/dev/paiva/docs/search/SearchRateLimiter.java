package dev.paiva.docs.search;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import dev.paiva.docs.auth.TooManyAttemptsException;

/**
 * Cada busca custa CPU (embedding local) ou dinheiro (Voyage). Um usuário, ou um
 * script com o token dele, não pode disparar milhares por minuto. Limite por usuário
 * numa janela fixa, contado no Redis (compartilhado entre as réplicas da API).
 */
@Component
class SearchRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(SearchRateLimiter.class);

    private static final RedisScript<List> INCREMENT = RedisScript.of("""
            local n = redis.call('INCR', KEYS[1])
            if n == 1 then redis.call('PEXPIRE', KEYS[1], ARGV[1]) end
            return {n, redis.call('PTTL', KEYS[1])}
            """, List.class);

    private final StringRedisTemplate redis;
    private final int perMinute;

    SearchRateLimiter(StringRedisTemplate redis, @Value("${app.rate-limit.search-per-minute:30}") int perMinute) {
        this.redis = redis;
        this.perMinute = perMinute;
    }

    void check(UUID userId) {
        List<?> r;
        try {
            r = redis.execute(INCREMENT, List.of("search:user:" + userId), "60000");
        } catch (RuntimeException e) {
            log.warn("Rate limit da busca indisponível, seguindo sem limite: {}", e.getMessage());
            return;
        }
        if (((Number) r.get(0)).longValue() > perMinute) {
            throw new TooManyAttemptsException(Duration.ofMillis(((Number) r.get(1)).longValue()));
        }
    }
}
