package com.motorfraude.infrastructure.config;

import java.time.Duration;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "fraude")
public record FraudeProperties(
        Topics topics,
        Duration dedupTtl,
        Duration stateMaxWindow,
        RateLimit rateLimit,
        Outbox outbox,
        Security security,
        Consumer consumer,
        Retention retention) {

    public record Retention(Duration sentOutbox, Duration alerts) {
    }

    public record Consumer(Duration retryInitial, Duration retryMax, int maxRetries) {
    }

    public record Security(Map<String, String> apiKeys) {
    }

    public record Topics(String transactions, String transactionsDlq, String rules, String alerts, String alertsDlq) {
    }

    public record Bucket(long capacity, long refillPerSecond) {
    }

    public record RateLimit(Bucket ingestion, Map<String, Bucket> channels) {
    }

    public record Outbox(Duration pollInterval, Duration pollJitter, int batchSize, int maxAttempts,
                         Duration backoffInitial, Duration backoffMax) {
    }
}
