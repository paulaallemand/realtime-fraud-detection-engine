package com.motorfraude.infrastructure.redis;

import java.time.Clock;
import java.time.Duration;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import com.motorfraude.infrastructure.config.FraudeProperties.Bucket;

@Component
public class RedisRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RedisRateLimiter.class);

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static final RedisScript<List> SCRIPT =
            RedisScript.of(new ClassPathResource("redis/token-bucket.lua"), List.class);

    private final StringRedisTemplate redis;
    private final Clock clock;

    public RedisRateLimiter(StringRedisTemplate redis, Clock clock) {
        this.redis = redis;
        this.clock = clock;
    }

    public record Decision(boolean allowed, Duration retryAfter) {
    }

    @SuppressWarnings("unchecked")
    public Decision tryConsume(String bucketKey, Bucket bucket) {
        try {
            List<Long> result = redis.execute(SCRIPT, List.of("ratelimit:" + bucketKey),
                    String.valueOf(bucket.capacity()), String.valueOf(bucket.refillPerSecond()),
                    String.valueOf(clock.millis()));
            boolean allowed = result.get(0) == 1L;
            return new Decision(allowed, Duration.ofMillis(result.get(1)));
        } catch (RuntimeException e) {
            log.warn("rate limiter indisponível, liberando (fail-open): {}", e.getMessage());
            return new Decision(true, Duration.ZERO);
        }
    }
}
