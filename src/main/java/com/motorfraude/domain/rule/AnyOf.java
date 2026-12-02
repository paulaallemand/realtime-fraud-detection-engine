package com.motorfraude.domain.rule;

import java.util.List;

/** OR: basta uma condição verdadeira. Para no primeiro verdadeiro (curto-circuito). */
public record AnyOf(List<Condition> conditions) implements Condition {

    public AnyOf {
        if (conditions == null || conditions.isEmpty()) throw new IllegalArgumentException("ANY_OF precisa de condições");
        conditions = List.copyOf(conditions);
    }

    @Override
    public boolean test(EvaluationContext ctx) {
        return conditions.stream().anyMatch(c -> c.test(ctx));
    }

    @Override
    public boolean requiresState() {
        return conditions.stream().anyMatch(Condition::requiresState);
    }
}
