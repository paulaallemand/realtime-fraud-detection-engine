package com.motorfraude.domain.rule;

import java.math.BigDecimal;
import java.util.Objects;

import com.motorfraude.domain.model.CustomerState;

/**
 * Desvio do perfil: dispara quando o valor é maior que {@code multiplier} vezes a média histórica
 * do cliente. Só vale com pelo menos {@code minHistory} transações no histórico: com duas ou três,
 * a média não representa o cliente e a regra viraria fonte de falso positivo.
 */
public record ProfileDeviation(BigDecimal multiplier, int minHistory) implements Condition {

    public ProfileDeviation {
        Objects.requireNonNull(multiplier, "multiplier");
        if (multiplier.compareTo(BigDecimal.ONE) <= 0) throw new IllegalArgumentException("multiplier deve ser maior que 1");
        if (minHistory < 1) throw new IllegalArgumentException("minHistory deve ser pelo menos 1");
    }

    @Override
    public boolean test(EvaluationContext ctx) {
        CustomerState state = ctx.requireState();
        if (state.historyCount() < minHistory) {
            return false;
        }
        return state.averageAmount()
                .map(avg -> ctx.transaction().amount().amount().compareTo(avg.multiply(multiplier)) > 0)
                .orElse(false);
    }

    @Override
    public boolean requiresState() {
        return true;
    }
}
