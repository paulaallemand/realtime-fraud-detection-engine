package com.motorfraude.domain.rule;

import java.time.Duration;
import java.util.Objects;

/**
 * Velocidade: dispara quando o cliente tem {@code minCount} ou mais transações dentro da janela
 * que termina no momento da transação atual (incluindo ela).
 *
 * <p>A janela é deslizante e usa o timestamp do evento, não o relógio do servidor: assim um
 * reprocessamento horas depois dá o mesmo resultado.
 */
public record Velocity(int minCount, Duration window) implements Condition {

    public Velocity {
        Objects.requireNonNull(window, "window");
        if (minCount < 2) throw new IllegalArgumentException("minCount deve ser pelo menos 2");
        if (window.isNegative() || window.isZero()) throw new IllegalArgumentException("janela deve ser positiva");
    }

    @Override
    public boolean test(EvaluationContext ctx) {
        return ctx.requireState().countWithin(window, ctx.transaction().timestamp()) >= minCount;
    }

    @Override
    public boolean requiresState() {
        return true;
    }
}
