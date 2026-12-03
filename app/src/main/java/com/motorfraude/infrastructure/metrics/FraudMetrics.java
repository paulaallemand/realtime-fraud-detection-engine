package com.motorfraude.infrastructure.metrics;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.motorfraude.domain.model.Severity;
import com.motorfraude.infrastructure.config.FraudeProperties;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;

@Component
public class FraudMetrics {

    private final Map<Severity, Counter> alerts = new EnumMap<>(Severity.class);
    private final Map<String, Counter> deadLetters = new HashMap<>();

    public FraudMetrics(MeterRegistry meters, JdbcClient jdbc, FraudeProperties props) {
        for (Severity severity : Severity.values()) {
            alerts.put(severity, Counter.builder("fraud.alerts")
                    .description("Alertas criados, por severidade")
                    .tag("severity", severity.name())
                    .register(meters));
        }
        for (String topic : List.of(props.topics().transactionsDlq(), props.topics().alertsDlq())) {
            deadLetters.put(topic, Counter.builder("fraud.dlq.messages")
                    .description("Mensagens enviadas para uma dead letter queue")
                    .tag("topic", topic)
                    .register(meters));
        }
        Gauge.builder("fraud.outbox.pending", jdbc, FraudMetrics::pending)
                .description("Linhas do outbox aguardando envio")
                .strongReference(true)
                .register(meters);
    }

    public void alertCreated(Severity severity) {
        alerts.get(severity).increment();
    }

    public void deadLettered(String topic) {
        deadLetters.get(topic).increment();
    }

    private static double pending(JdbcClient jdbc) {
        return jdbc.sql("SELECT count(*) FROM outbox WHERE status = 'PENDING'").query(Long.class).single();
    }
}
