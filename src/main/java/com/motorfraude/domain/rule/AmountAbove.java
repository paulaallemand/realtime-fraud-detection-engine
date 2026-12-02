package com.motorfraude.domain.rule;

import java.util.Objects;

import com.motorfraude.domain.model.Money;

/**
 * Limiar de valor: dispara quando o valor é estritamente maior que o limite.
 * Transação em outra moeda não dispara (o protótipo não converte câmbio; ver limitações).
 */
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
