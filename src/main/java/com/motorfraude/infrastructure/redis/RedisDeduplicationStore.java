package com.motorfraude.infrastructure.redis;

import java.util.UUID;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import com.motorfraude.domain.port.DeduplicationStore;
import com.motorfraude.infrastructure.config.FraudeProperties;

/** Deduplicação no Redis com TTL (SET com expiração). Segunda camada de idempotência. */
@Component
public class RedisDeduplicationStore implements DeduplicationStore {

    private final StringRedisTemplate redis;
    private final FraudeProperties props;

    public RedisDeduplicationStore(StringRedisTemplate redis, FraudeProperties props) {
        this.redis = redis;
        this.props = props;
    }

    @Override
    public boolean isProcessed(UUID transactionId) {
        return Boolean.TRUE.equals(redis.hasKey(key(transactionId)));
    }

    @Override
    public void markProcessed(UUID transactionId) {
        redis.opsForValue().set(key(transactionId), "1", props.dedupTtl());
    }

    private static String key(UUID transactionId) {
        return "dedup:tx:" + transactionId;
    }
}
