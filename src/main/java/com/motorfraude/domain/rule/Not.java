package com.motorfraude.domain.rule;

import java.util.Objects;

/** NOT: inverte a condição interna. */
public record Not(Condition condition) implements Condition {

    public Not {
        Objects.requireNonNull(condition, "condition");
    }

    @Override
    public boolean test(EvaluationContext ctx) {
        return !condition.test(ctx);
    }

    @Override
    public boolean requiresState() {
        return condition.requiresState();
    }
}
