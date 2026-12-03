package com.motorfraude.domain.rule;

import java.time.Duration;
import java.util.Objects;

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
