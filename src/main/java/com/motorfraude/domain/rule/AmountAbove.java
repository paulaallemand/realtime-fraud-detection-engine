package com.motorfraude.domain.rule;

import java.util.Objects;

import com.motorfraude.domain.model.Money;

public record AmountAbove(Money limit) implements Condition {

    public AmountAbove {
        Objects.requireNonNull(limit, "limit");
    }

    @Override
    public boolean test(EvaluationContext ctx) {
        Money amount = ctx.transaction().amount();
        return amount.currency().equals(limit.currency()) && amount.isGreaterThan(limit);
    }

    @Override
    public boolean requiresState() {
        return false;
    }
}
