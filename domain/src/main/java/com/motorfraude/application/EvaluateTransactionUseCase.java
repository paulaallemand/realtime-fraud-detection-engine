package com.motorfraude.application;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.time.Clock;
import java.util.Optional;

import com.motorfraude.domain.model.Alert;
import com.motorfraude.domain.model.CustomerState;
import com.motorfraude.domain.model.Transaction;
import com.motorfraude.domain.port.AlertRepository;
import com.motorfraude.domain.port.CustomerStateStore;
import com.motorfraude.domain.port.DeduplicationStore;
import com.motorfraude.domain.rule.EvaluationContext;
import com.motorfraude.domain.rule.EvaluationResult;
import com.motorfraude.domain.rule.RuleEngine;
import com.motorfraude.domain.rule.RuleRegistry;

public class EvaluateTransactionUseCase {

    private static final Logger log = System.getLogger(EvaluateTransactionUseCase.class.getName());

    public enum Status { DUPLICATE, CLEAN, ALERT_CREATED, ALERT_ALREADY_EXISTED }

    public record Outcome(Status status, EvaluationResult evaluation, Optional<Alert> alert) {

        static Outcome duplicate() {
            return new Outcome(Status.DUPLICATE, null, Optional.empty());
        }
    }

    private final RuleRegistry rules;
    private final RuleEngine engine;
    private final CustomerStateStore stateStore;
    private final DeduplicationStore dedup;
    private final AlertRepository alerts;
    private final Clock clock;

    public EvaluateTransactionUseCase(RuleRegistry rules, RuleEngine engine, CustomerStateStore stateStore,
                                      DeduplicationStore dedup, AlertRepository alerts, Clock clock) {
        this.rules = rules;
        this.engine = engine;
        this.stateStore = stateStore;
        this.dedup = dedup;
        this.alerts = alerts;
        this.clock = clock;
    }

    public Outcome handle(Transaction tx) {
        if (alreadyProcessed(tx)) {
            return Outcome.duplicate();
        }

        EvaluationContext ctx = loadState(tx)
                .map(state -> EvaluationContext.withState(tx, state))
                .orElseGet(() -> EvaluationContext.withoutState(tx));

        EvaluationResult result = engine.evaluate(rules.all(), ctx);

        Outcome outcome;
        if (result.isSuspicious()) {
            Alert alert = Alert.create(tx, result.hits(), result.score(), result.severity().orElseThrow(),
                    result.isPartial(), clock.instant());
            boolean inserted = alerts.saveWithOutbox(alert);
            outcome = new Outcome(inserted ? Status.ALERT_CREATED : Status.ALERT_ALREADY_EXISTED, result, Optional.of(alert));
        } else {
            outcome = new Outcome(Status.CLEAN, result, Optional.empty());
        }

        markProcessed(tx);
        return outcome;
    }

    private boolean alreadyProcessed(Transaction tx) {
        try {
            return dedup.isProcessed(tx.transactionId());
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "deduplicação indisponível, seguindo (UNIQUE do Postgres garante): {0}", e.getMessage());
            return false;
        }
    }

    private Optional<CustomerState> loadState(Transaction tx) {
        try {
            return Optional.of(stateStore.recordAndLoad(tx));
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "estado do cliente indisponível, avaliação parcial: {0}", e.getMessage());
            return Optional.empty();
        }
    }

    private void markProcessed(Transaction tx) {
        try {
            dedup.markProcessed(tx.transactionId());
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "não foi possível marcar a transação como processada: {0}", e.getMessage());
        }
    }
}
