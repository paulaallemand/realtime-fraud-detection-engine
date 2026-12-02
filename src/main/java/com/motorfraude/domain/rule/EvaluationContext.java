package com.motorfraude.domain.rule;

import java.util.Objects;
import java.util.Optional;

import com.motorfraude.domain.model.CustomerState;
import com.motorfraude.domain.model.Transaction;

/**
 * O que uma regra enxerga: a transação e, se disponível, o estado do cliente.
 * O estado vem vazio quando o Redis está fora; aí só as regras sem estado são avaliadas.
 */
public record EvaluationContext(Transaction transaction, Optional<CustomerState> state) {

    public EvaluationContext {
        Objects.requireNonNull(transaction, "transaction");
        Objects.requireNonNull(state, "state");
    }

    public static EvaluationContext withState(Transaction tx, CustomerState state) {
        return new EvaluationContext(tx, Optional.of(state));
    }

    public static EvaluationContext withoutState(Transaction tx) {
        return new EvaluationContext(tx, Optional.empty());
    }

    /** Usado só por condições que declararam {@code requiresState() == true}. */
    CustomerState requireState() {
        return state.orElseThrow(() -> new IllegalStateException("estado do cliente indisponível"));
    }
}
