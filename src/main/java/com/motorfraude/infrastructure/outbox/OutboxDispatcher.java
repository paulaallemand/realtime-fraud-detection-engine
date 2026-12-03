package com.motorfraude.infrastructure.outbox;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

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

/**
 * Despachante do outbox: lê alertas pendentes e publica em fraud-alerts.
 *
 * <ul>
 *   <li>Pega as linhas com {@code FOR UPDATE SKIP LOCKED}: duas instâncias não enviam a mesma.</li>
 *   <li>Sucesso: marca SENT.</li>
 *   <li>Falha: agenda nova tentativa com backoff exponencial e jitter. Esgotadas as tentativas,
 *       marca DEAD e manda para a DLQ de alertas.</li>
 *   <li>Circuit breaker aberto: para o lote e deixa tudo PENDING. Nada se perde; o alerta sai
 *       quando o Kafka voltar.</li>
 * </ul>
 * Entrega at-least-once: o consumidor final deduplica pelo alertId, que é determinístico.
 */
@Component
public class OutboxDispatcher {

    private static final Logger log = LoggerFactory.getLogger(OutboxDispatcher.class);

    private record Pending(long id, int attempts, String payload, String customerId) {
    }

    private final JdbcClient jdbc;
    private final KafkaTemplate<String, String> kafka;
    private final FraudeProperties props;
    private final CircuitBreaker breaker;
    private final Clock clock;

    public OutboxDispatcher(JdbcClient jdbc, KafkaTemplate<String, String> kafka, FraudeProperties props,
                            CircuitBreakerRegistry breakers, Clock clock) {
        this.jdbc = jdbc;
        this.kafka = kafka;
        this.props = props;
        this.breaker = breakers.circuitBreaker("kafka-alerts");
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${fraude.outbox.poll-interval}")
    public void tick() throws InterruptedException {
        // Jitter no polling: instâncias não consultam o banco no mesmo instante.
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
                        SELECT o.id, o.attempts, o.payload::text AS payload, a.customer_id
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
                        rs.getString("payload"), rs.getString("customer_id")))
                .list();

        int sent = 0;
        for (Pending p : batch) {
            try {
                breaker.executeCallable(() -> {
                    kafka.send(props.topics().alerts(), p.customerId(), p.payload()).get(5, TimeUnit.SECONDS);
                    return null;
                });
                markSent(p.id(), now);
                sent++;
            } catch (CallNotPermittedException e) {
                log.warn("circuit breaker do Kafka aberto; {} alertas aguardam no outbox", batch.size() - sent);
                break;
            } catch (Exception e) {
                onFailure(p, e);
            }
        }
        return sent;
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

    /** Backoff exponencial (initial * 2^(n-1), limitado ao máximo) com até 20% de jitter. */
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
