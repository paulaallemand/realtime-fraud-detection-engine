package com.motorfraude.infrastructure.notification;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.motorfraude.infrastructure.config.FraudeProperties;
import com.motorfraude.infrastructure.outbox.OutboxStore;
import com.motorfraude.infrastructure.redis.RedisRateLimiter;

import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import jakarta.annotation.PreDestroy;

@Component
public class NotificationDispatcher {

    private static final Duration BLOCKED_DELAY = Duration.ofSeconds(1);

    private record InFlight(OutboxStore.Pending pending, CompletableFuture<Void> result) {
    }

    private final OutboxStore store;
    private final RedisRateLimiter limiter;
    private final FraudeProperties props;
    private final CircuitBreakerRegistry breakers;
    private final BulkheadRegistry bulkheads;
    private final Map<String, NotificationChannel> channels;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public NotificationDispatcher(OutboxStore store, RedisRateLimiter limiter, FraudeProperties props,
                                  CircuitBreakerRegistry breakers, BulkheadRegistry bulkheads,
                                  List<NotificationChannel> channels) {
        this.store = store;
        this.limiter = limiter;
        this.props = props;
        this.breakers = breakers;
        this.bulkheads = bulkheads;
        this.channels = channels.stream().collect(Collectors.toMap(NotificationChannel::name, Function.identity()));
    }

    @Scheduled(fixedDelayString = "${fraude.outbox.poll-interval}")
    @Transactional
    public void dispatch() {
        List<InFlight> inFlight = new ArrayList<>();
        for (OutboxStore.Pending p : store.lockPending(List.copyOf(channels.keySet()))) {
            RedisRateLimiter.Decision decision =
                    limiter.tryConsume("channel:" + p.channel(), props.rateLimit().channels().get(p.channel()));
            if (!decision.allowed()) {
                store.defer(p, decision.retryAfter());
                continue;
            }
            inFlight.add(new InFlight(p, send(p)));
        }
        for (InFlight f : inFlight) {
            try {
                f.result().get(6, TimeUnit.SECONDS);
                store.markSent(f.pending());
            } catch (ExecutionException e) {
                if (e.getCause() instanceof CallNotPermittedException || e.getCause() instanceof BulkheadFullException) {
                    store.defer(f.pending(), BLOCKED_DELAY);
                } else {
                    store.fail(f.pending(), e.getCause());
                }
            } catch (TimeoutException e) {
                store.fail(f.pending(), e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private CompletableFuture<Void> send(OutboxStore.Pending p) {
        String instance = p.channel().toLowerCase(Locale.ROOT);
        NotificationChannel channel = channels.get(p.channel());
        return CompletableFuture
                .runAsync(() -> bulkheads.bulkhead(instance).executeRunnable(
                        () -> breakers.circuitBreaker(instance).executeRunnable(
                                () -> channel.send(p.customerId(), p.payload()))), executor)
                .orTimeout(5, TimeUnit.SECONDS);
    }

    @PreDestroy
    void shutdown() {
        executor.close();
    }
}
