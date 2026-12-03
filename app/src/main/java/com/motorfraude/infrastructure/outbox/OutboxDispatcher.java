package com.motorfraude.infrastructure.outbox;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.motorfraude.infrastructure.config.FraudeProperties;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

@Component
public class OutboxDispatcher {

    private static final Logger log = LoggerFactory.getLogger(OutboxDispatcher.class);
    private static final Duration BLOCKED_DELAY = Duration.ofSeconds(1);

    private final OutboxStore store;
    private final KafkaTemplate<String, String> kafka;
    private final FraudeProperties props;
    private final CircuitBreaker breaker;
    private final Clock clock;
    private final Timer latency;
    private final TransactionTemplate transaction;

    public OutboxDispatcher(OutboxStore store, KafkaTemplate<String, String> kafka, FraudeProperties props,
                            CircuitBreakerRegistry breakers, Clock clock, MeterRegistry meters,
                            PlatformTransactionManager transactionManager) {
        this.transaction = new TransactionTemplate(transactionManager);
        this.store = store;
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

    public int dispatchBatch() {
        return transaction.execute(status -> publishLockedBatch());
    }

    private int publishLockedBatch() {
        List<OutboxStore.Pending> batch = store.lockPending(List.of("FRAUD_ALERTS"));
        List<CompletableFuture<?>> sends = batch.stream().<CompletableFuture<?>>map(this::send).toList();

        int sent = 0;
        int blocked = 0;
        for (int i = 0; i < batch.size(); i++) {
            OutboxStore.Pending p = batch.get(i);
            try {
                sends.get(i).get(6, TimeUnit.SECONDS);
                latency.record(Duration.between(p.transactionTimestamp(), clock.instant()));
                store.markSent(p);
                sent++;
            } catch (ExecutionException e) {
                if (e.getCause() instanceof CallNotPermittedException) {
                    store.defer(p, BLOCKED_DELAY);
                    blocked++;
                } else {
                    store.fail(p, e.getCause());
                }
            } catch (TimeoutException e) {
                store.fail(p, e);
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

    private CompletableFuture<?> send(OutboxStore.Pending p) {
        try {
            return breaker
                    .executeCompletionStage(() -> kafka.send(props.topics().alerts(), p.customerId(), p.payload())
                            .orTimeout(5, TimeUnit.SECONDS))
                    .toCompletableFuture();
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }
}
