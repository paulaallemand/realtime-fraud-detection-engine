package com.motorfraude.infrastructure.messaging;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.motorfraude.domain.model.Alert;

public record AlertMessage(
        UUID alertId,
        UUID transactionId,
        String customerId,
        List<String> ruleIds,
        double score,
        String severity,
        Instant createdAt) {

    public static AlertMessage from(Alert alert) {
        return new AlertMessage(alert.alertId(), alert.transactionId(), alert.customerId(),
                alert.ruleIds(), alert.score(), alert.severity().name(), alert.createdAt());
    }
}
