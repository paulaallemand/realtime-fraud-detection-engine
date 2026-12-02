package com.motorfraude.domain.rule;

import java.util.Objects;
import java.util.Set;

import com.motorfraude.domain.model.Transaction;

/** Lista de bloqueio: dispara se o comerciante ou o dispositivo da transação está na lista. */
public record Blocklist(Field field, Set<String> values) implements Condition {

    public enum Field { MERCHANT, DEVICE }

    public Blocklist {
        Objects.requireNonNull(field, "field");
        if (values == null || values.isEmpty()) throw new IllegalArgumentException("lista de bloqueio vazia");
        values = Set.copyOf(values); // HashSet imutável: busca O(1)
    }

    @Override
    public boolean test(EvaluationContext ctx) {
        Transaction tx = ctx.transaction();
        return switch (field) {
            case MERCHANT -> values.contains(tx.merchantId());
            case DEVICE -> tx.device().map(values::contains).orElse(false);
        };
    }

    @Override
    public boolean requiresState() {
        return false;
    }
}
