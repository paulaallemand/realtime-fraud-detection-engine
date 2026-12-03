package com.motorfraude.infrastructure.config;

import java.time.Duration;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Configuração do motor, prefixo {@code fraude} no application.yml. */
@ConfigurationProperties(prefix = "fraude")
public record FraudeProperties(
        Topics topics,
        Duration dedupTtl,
        Duration stateMaxWindow,
        RateLimit rateLimit,
        Outbox outbox) {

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
