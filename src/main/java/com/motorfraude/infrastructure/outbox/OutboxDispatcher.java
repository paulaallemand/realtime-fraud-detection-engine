package com.motorfraude.infrastructure.outbox;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.motorfraude.infrastructure.config.FraudeProperties;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

@Component
public class OutboxDispatcher {

    private static final Logger log = LoggerFactory.getLogger(OutboxDispatcher.class);

    private record Pending(long id, int attempts, String payload, String customerId, Instant transactionTimestamp) {
    }

    private final JdbcClient jdbc;
    private final KafkaTemplate<String, String> kafka;
    private final FraudeProperties props;
    private final CircuitBreaker breaker;
    private final Clock clock;
    private final Timer latency;

    public OutboxDispatcher(JdbcClient jdbc, KafkaTemplate<String, String> kafka, FraudeProperties props,
                            CircuitBreakerRegistry breakers, Clock clock, MeterRegistry meters) {
        this.jdbc = jdbc;
        this.kafka = kafka;
        this.props = props;
        this.breaker = breakers.circuitBreaker("kafka-alerts");
        this.clock = clock;
        this.latency = Timer.builder("fraud.detection.latency")
                .description("Tempo entre o horário da transação e a publicação do alerta")
                .publishPercentiles(0.5, 0.95, 0.99)
                .publishPercentileHistogram()
                .register(meters);
    }

    @Scheduled(fixedDelayString = "${fraude.outbox.poll-interval}")
    public void tick() throws InterruptedException {
        long jitter = props.outbox().pollJitter().toMillis();
        if (jitter > 0) {
            Thread.sleep(ThreadLocalRandom.current().nextLong(jitter));
        }
        dispatchBatch();
    }

    @Transactional
    public int dispatchBatch() {
        Instant now = clock.instant();
        List<Pending> batch = jdbc.sql("""
                        SELECT o.id, o.attempts, o.payload::text AS payload, a.customer_id, a.transaction_timestamp
                        FROM outbox o
                        JOIN alert a ON a.alert_id = o.alert_id
                        WHERE o.status = 'PENDING' AND o.next_attempt_at <= :now
                        ORDER BY o.id
                        LIMIT :limit
                        FOR UPDATE OF o SKIP LOCKED
                        """)
                .param("now", java.time.OffsetDateTime.ofInstant(now, java.time.ZoneOffset.UTC))
                .param("limit", props.outbox().batchSize())
                .query((rs, row) -> new Pending(rs.getLong("id"), rs.getInt("attempts"),
                        rs.getString("payload"), rs.getString("customer_id"),
                        rs.getObject("transaction_timestamp", java.time.OffsetDateTime.class).toInstant()))
                .list();

        List<CompletableFuture<?>> sends = batch.stream().<CompletableFuture<?>>map(this::send).toList();

        int sent = 0;
        int blocked = 0;
        for (int i = 0; i < batch.size(); i++) {
            Pending p = batch.get(i);
            try {
                sends.get(i).get(6, TimeUnit.SECONDS);
                latency.record(Duration.between(p.transactionTimestamp(), clock.instant()));
                markSent(p.id(), clock.instant());
                sent++;
            } catch (ExecutionException e) {
                if (e.getCause() instanceof CallNotPermittedException) {
                    blocked++;
                } else {
                    onFailure(p, e);
                }
            } catch (TimeoutException e) {
                onFailure(p, e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        if (blocked > 0) {
            log.warn("circuit breaker do Kafka aberto; {} alertas aguardam no outbox", blocked);
        }
        return sent;
    }

    private CompletableFuture<?> send(Pending p) {
        try {
            return breaker
                    .executeCompletionStage(() -> kafka.send(props.topics().alerts(), p.customerId(), p.payload())
                            .orTimeout(5, TimeUnit.SECONDS))
                    .toCompletableFuture();
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    private void markSent(long id, Instant now) {
        jdbc.sql("UPDATE outbox SET status = 'SENT', attempts = attempts + 1, sent_at = :now WHERE id = :id")
                .param("now", java.time.OffsetDateTime.ofInstant(now, java.time.ZoneOffset.UTC))
                .param("id", id)
                .update();
    }

    private void onFailure(Pending p, Exception e) {
        int attempts = p.attempts() + 1;
        if (attempts >= props.outbox().maxAttempts()) {
            log.error("alerta esgotou as tentativas; indo para a DLQ: {}", e.getMessage());
            kafka.send(props.topics().alertsDlq(), p.customerId(), p.payload());
            jdbc.sql("UPDATE outbox SET status = 'DEAD', attempts = :attempts, last_error = :err WHERE id = :id")
                    .param("attempts", attempts).param("err", truncate(e.getMessage())).param("id", p.id())
                    .update();
            return;
        }
        Instant next = clock.instant().plus(backoff(attempts));
        jdbc.sql("""
                        UPDATE outbox SET attempts = :attempts, last_error = :err, next_attempt_at = :next
                        WHERE id = :id
                        """)
                .param("attempts", attempts)
                .param("err", truncate(e.getMessage()))
                .param("next", java.time.OffsetDateTime.ofInstant(next, java.time.ZoneOffset.UTC))
                .param("id", p.id())
                .update();
    }

    Duration backoff(int attempt) {
        Duration initial = props.outbox().backoffInitial();
        Duration max = props.outbox().backoffMax();
        long base = Math.min(max.toMillis(), initial.toMillis() * (1L << Math.min(attempt - 1, 20)));
        long jitter = ThreadLocalRandom.current().nextLong(base / 5 + 1);
        return Duration.ofMillis(base + jitter);
    }

    private static String truncate(String s) {
        if (s == null) return null;
        return s.length() > 500 ? s.substring(0, 500) : s;
    }
}
