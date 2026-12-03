package com.motorfraude.domain.rule;

import java.util.Objects;
import java.util.Set;

import com.motorfraude.domain.model.Transaction;

public record Blocklist(Field field, Set<String> values) implements Condition {

    public enum Field { MERCHANT, DEVICE }

    public Blocklist {
        Objects.requireNonNull(field, "field");
        if (values == null || values.isEmpty()) throw new IllegalArgumentException("lista de bloqueio vazia");
        values = Set.copyOf(values);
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
