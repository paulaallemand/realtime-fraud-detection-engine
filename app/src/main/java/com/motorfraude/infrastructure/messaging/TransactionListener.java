package com.motorfraude.infrastructure.messaging;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import com.motorfraude.application.EvaluateTransactionUseCase;
import com.motorfraude.domain.model.Transaction;
import com.motorfraude.infrastructure.metrics.FraudMetrics;

import tools.jackson.databind.ObjectMapper;

@Component
public class TransactionListener {

    private final ObjectMapper json;
    private final EvaluateTransactionUseCase useCase;

    private final FraudMetrics metrics;

    public TransactionListener(ObjectMapper json, EvaluateTransactionUseCase useCase, FraudMetrics metrics) {
        this.metrics = metrics;
        this.json = json;
        this.useCase = useCase;
    }

    @KafkaListener(topics = "${fraude.topics.transactions}", groupId = "${spring.kafka.consumer.group-id}")
    public void onTransaction(String payload) {
        Transaction tx = json.readValue(payload, TransactionEvent.class).toDomain();
        EvaluateTransactionUseCase.Outcome outcome = useCase.handle(tx);
        if (outcome.status() == EvaluateTransactionUseCase.Status.ALERT_CREATED) {
            outcome.alert().ifPresent(alert -> metrics.alertCreated(alert.severity()));
        }
    }
}
