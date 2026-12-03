package com.motorfraude.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.time.Clock;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;

import com.motorfraude.infrastructure.config.FraudeProperties.Bucket;
import com.motorfraude.infrastructure.redis.RedisRateLimiter;

class RedisRateLimiterTest {

    @Test
    void comORedisForaOPedidoPassa() {
        StringRedisTemplate fora = mock(StringRedisTemplate.class, invocation -> {
            throw new RedisConnectionFailureException("redis fora");
        });

        RedisRateLimiter.Decision decisao = new RedisRateLimiter(fora, Clock.systemUTC())
                .tryConsume("ingestion:teste", new Bucket(1, 1));

        assertThat(decisao.allowed()).isTrue();
        assertThat(decisao.retryAfter()).isZero();
    }
}
