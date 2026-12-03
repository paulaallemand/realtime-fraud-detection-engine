package com.motorfraude.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public record Transaction(
        UUID transactionId,
        String customerId,
        Money amount,
        String merchantId,
        String merchantCategory,
        Channel channel,
        String deviceId,
        GeoLocation location,
        Instant timestamp) {

    public Transaction {
        Objects.requireNonNull(transactionId, "transactionId");
        requireText(customerId, "customerId");
        Objects.requireNonNull(amount, "amount");
        requireText(merchantId, "merchantId");
        if (merchantCategory == null || !merchantCategory.matches("^[0-9]{4}$")) {
            throw new IllegalArgumentException("merchantCategory deve ser um MCC de 4 dígitos");
        }
        Objects.requireNonNull(channel, "channel");
        Objects.requireNonNull(timestamp, "timestamp");
    }

    public Optional<String> device() {
        return Optional.ofNullable(deviceId).filter(d -> !d.isBlank());
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " é obrigatório");
        }
    }
}
