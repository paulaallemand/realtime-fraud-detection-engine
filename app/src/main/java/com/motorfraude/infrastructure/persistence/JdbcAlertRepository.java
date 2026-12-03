package com.motorfraude.infrastructure.persistence;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.motorfraude.domain.model.Alert;
import com.motorfraude.domain.model.Severity;
import com.motorfraude.domain.port.AlertRepository;
import com.motorfraude.infrastructure.messaging.AlertMessage;

import tools.jackson.databind.ObjectMapper;

@Repository
public class JdbcAlertRepository implements AlertRepository {

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    public JdbcAlertRepository(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    @Transactional
    public boolean saveWithOutbox(Alert alert) {
        int inserted = jdbc.sql("""
                        INSERT INTO alert (alert_id, transaction_id, customer_id, score, severity, partial,
                                           rule_hits, transaction_timestamp, created_at)
                        VALUES (:alertId, :transactionId, :customerId, :score, :severity, :partial,
                                CAST(:hits AS jsonb), :transactionTimestamp, :createdAt)
                        ON CONFLICT DO NOTHING
                        """)
                .param("alertId", alert.alertId())
                .param("transactionId", alert.transactionId())
                .param("customerId", alert.customerId())
                .param("score", alert.score())
                .param("severity", alert.severity().name())
                .param("partial", alert.partial())
                .param("hits", json.writeValueAsString(alert.hits()))
                .param("transactionTimestamp", utc(alert.transactionTimestamp()))
                .param("createdAt", utc(alert.createdAt()))
                .update();

        if (inserted == 0) {
            return false;
        }

        String payload = json.writeValueAsString(AlertMessage.from(alert));
        for (String channel : channelsFor(alert.severity())) {
            jdbc.sql("""
                            INSERT INTO outbox (alert_id, channel, payload)
                            VALUES (:alertId, :channel, CAST(:payload AS jsonb))
                            """)
                    .param("alertId", alert.alertId())
                    .param("channel", channel)
                    .param("payload", payload)
                    .update();
        }
        return true;
    }

    private static List<String> channelsFor(Severity severity) {
        List<String> channels = new ArrayList<>(List.of("FRAUD_ALERTS"));
        if (severity.compareTo(Severity.MEDIUM) >= 0) {
            channels.add("PUSH");
        }
        if (severity.compareTo(Severity.HIGH) >= 0) {
            channels.add("EMAIL");
        }
        return channels;
    }

    private static OffsetDateTime utc(java.time.Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
