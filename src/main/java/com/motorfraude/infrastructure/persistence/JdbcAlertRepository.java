package com.motorfraude.infrastructure.persistence;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.motorfraude.domain.model.Alert;
import com.motorfraude.domain.port.AlertRepository;
import com.motorfraude.infrastructure.messaging.AlertMessage;

import tools.jackson.databind.ObjectMapper;

/**
 * Alerta e outbox gravados na mesma transação do Postgres (Transactional Outbox).
 *
 * <p>{@code ON CONFLICT DO NOTHING} cobre a restrição UNIQUE em transaction_id (e no alert_id):
 * se o alerta já existe, nada é inserido e o outbox não ganha uma segunda mensagem.
 */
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

        jdbc.sql("""
                        INSERT INTO outbox (alert_id, channel, payload)
                        VALUES (:alertId, 'FRAUD_ALERTS', CAST(:payload AS jsonb))
                        """)
                .param("alertId", alert.alertId())
                .param("payload", json.writeValueAsString(AlertMessage.from(alert)))
                .update();
        return true;
    }

    private static OffsetDateTime utc(java.time.Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
