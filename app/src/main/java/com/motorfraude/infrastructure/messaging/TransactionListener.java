package com.motorfraude.infrastructure.messaging;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import com.motorfraude.application.EvaluateTransactionUseCase;
import com.motorfraude.domain.model.Transaction;

import tools.jackson.databind.ObjectMapper;

@Component
public class TransactionListener {

    private final ObjectMapper json;
    private final EvaluateTransactionUseCase useCase;

    public TransactionListener(ObjectMapper json, EvaluateTransactionUseCase useCase) {
        this.json = json;
        this.useCase = useCase;
    }

    @KafkaListener(topics = "${fraude.topics.transactions}", groupId = "${spring.kafka.consumer.group-id}")
    public void onTransaction(String payload) {
        Transaction tx = json.readValue(payload, TransactionEvent.class).toDomain();
        useCase.handle(tx);
    }
}
