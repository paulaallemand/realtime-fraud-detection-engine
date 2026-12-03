package com.motorfraude.infrastructure.outbox;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import com.motorfraude.infrastructure.config.FraudeProperties;
import com.motorfraude.infrastructure.metrics.FraudMetrics;

@Component
public class OutboxStore {

    private static final Logger log = LoggerFactory.getLogger(OutboxStore.class);

    public record Pending(long id, String channel, int attempts, String payload, String customerId,
                          Instant transactionTimestamp) {
    }

    private final JdbcClient jdbc;
    private final KafkaTemplate<String, String> kafka;
    private final FraudeProperties props;
    private final Clock clock;
    private final FraudMetrics metrics;

    public OutboxStore(JdbcClient jdbc, KafkaTemplate<String, String> kafka, FraudeProperties props, Clock clock,
                       FraudMetrics metrics) {
        this.metrics = metrics;
        this.jdbc = jdbc;
        this.kafka = kafka;
        this.props = props;
        this.clock = clock;
    }

    public List<Pending> lockPending(List<String> channels) {
        return jdbc.sql("""
                        SELECT o.id, o.channel, o.attempts, o.payload::text AS payload, a.customer_id,
                               a.transaction_timestamp
                        FROM outbox o
                        JOIN alert a ON a.alert_id = o.alert_id
                        WHERE o.status = 'PENDING' AND o.next_attempt_at <= :now AND o.channel IN (:channels)
                        ORDER BY o.id
                        LIMIT :limit
                        FOR UPDATE OF o SKIP LOCKED
                        """)
                .param("now", utc(clock.instant()))
                .param("channels", channels)
                .param("limit", props.outbox().batchSize())
                .query((rs, row) -> new Pending(rs.getLong("id"), rs.getString("channel"), rs.getInt("attempts"),
                        rs.getString("payload"), rs.getString("customer_id"),
                        rs.getObject("transaction_timestamp", OffsetDateTime.class).toInstant()))
                .list();
    }

    public void markSent(Pending p) {
        jdbc.sql("UPDATE outbox SET status = 'SENT', attempts = attempts + 1, sent_at = :now WHERE id = :id")
                .param("now", utc(clock.instant()))
                .param("id", p.id())
                .update();
    }

    public void defer(Pending p, Duration delay) {
        jdbc.sql("UPDATE outbox SET next_attempt_at = :next WHERE id = :id")
                .param("next", utc(clock.instant().plus(delay)))
                .param("id", p.id())
                .update();
    }

    public void fail(Pending p, Throwable e) {
        int attempts = p.attempts() + 1;
        if (attempts >= props.outbox().maxAttempts() && deadLetter(p)) {
            log.error("alerta esgotou as tentativas no canal {} e foi para a DLQ: {}", p.channel(), e.getMessage());
            jdbc.sql("UPDATE outbox SET status = 'DEAD', attempts = :attempts, last_error = :err WHERE id = :id")
                    .param("attempts", attempts).param("err", truncate(e.toString())).param("id", p.id())
                    .update();
            return;
        }
        jdbc.sql("""
                        UPDATE outbox SET attempts = :attempts, last_error = :err, next_attempt_at = :next
                        WHERE id = :id
                        """)
                .param("attempts", attempts)
                .param("err", truncate(e.toString()))
                .param("next", utc(clock.instant().plus(backoff(attempts))))
                .param("id", p.id())
                .update();
    }

    private boolean deadLetter(Pending p) {
        try {
            kafka.send(props.topics().alertsDlq(), p.customerId(), p.payload()).get(5, TimeUnit.SECONDS);
            metrics.deadLettered(props.topics().alertsDlq());
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException | TimeoutException | RuntimeException e) {
            log.warn("DLQ não confirmou o alerta do canal {}; ele continua no outbox: {}", p.channel(), e.getMessage());
            return false;
        }
    }

    Duration backoff(int attempt) {
        Duration initial = props.outbox().backoffInitial();
        Duration max = props.outbox().backoffMax();
        long base = Math.min(max.toMillis(), initial.toMillis() * (1L << Math.min(attempt - 1, 20)));
        long jitter = ThreadLocalRandom.current().nextLong(base / 5 + 1);
        return Duration.ofMillis(base + jitter);
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static String truncate(String s) {
        return s.length() > 500 ? s.substring(0, 500) : s;
    }
}
