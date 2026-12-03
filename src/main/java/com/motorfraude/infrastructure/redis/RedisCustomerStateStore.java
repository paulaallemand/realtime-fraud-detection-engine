package com.motorfraude.infrastructure.redis;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import com.motorfraude.domain.model.CustomerState;
import com.motorfraude.domain.model.Transaction;
import com.motorfraude.domain.port.CustomerStateStore;
import com.motorfraude.infrastructure.config.FraudeProperties;

/**
 * Estado do cliente no Redis, numa ida e volta só (script Lua, ver customer-state.lua).
 * Janela de velocidade em sorted set; perfil em hash; dispositivos em set.
 */
@Component
public class RedisCustomerStateStore implements CustomerStateStore {

    /** Perfil e dispositivos vivem 30 dias: é o que dá memória ao motor sobre o cliente. */
    private static final Duration PROFILE_TTL = Duration.ofDays(30);

    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> SCRIPT =
            RedisScript.of(new ClassPathResource("redis/customer-state.lua"), List.class);

    private final StringRedisTemplate redis;
    private final FraudeProperties props;

    public RedisCustomerStateStore(StringRedisTemplate redis, FraudeProperties props) {
        this.redis = redis;
        this.props = props;
    }

    @Override
    @SuppressWarnings("unchecked")
    public CustomerState recordAndLoad(Transaction tx) {
        String prefix = "cust:" + tx.customerId();
        List<Object> result = redis.execute(SCRIPT,
                List.of(prefix + ":window", prefix + ":profile", prefix + ":devices"),
                tx.transactionId().toString(),
                String.valueOf(tx.timestamp().toEpochMilli()),
                String.valueOf(props.stateMaxWindow().toMillis()),
                tx.amount().amount().toPlainString(),
                tx.device().orElse(""),
                String.valueOf(PROFILE_TTL.toSeconds()));

        List<Instant> timestamps = ((List<Object>) result.get(0)).stream()
                .map(o -> Instant.ofEpochMilli((long) Double.parseDouble(String.valueOf(o))))
                .toList();
        long count = Long.parseLong(String.valueOf(result.get(1)));
        BigDecimal sum = new BigDecimal(String.valueOf(result.get(2)));
        boolean deviceKnown = Long.parseLong(String.valueOf(result.get(3))) == 1L;
        return new CustomerState(timestamps, count, sum, deviceKnown);
    }
}
