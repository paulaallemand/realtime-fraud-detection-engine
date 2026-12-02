package com.motorfraude.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Transação financeira recebida pelo motor.
 *
 * <p>O {@code transactionId} nasce na origem e é a chave de idempotência: se o motor gerasse o
 * ID, um reenvio do produtor viraria uma transação nova e um alerta duplicado.
 * O {@code customerId} é a chave de partição no Kafka, o que garante ordem por cliente.
 */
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
