package com.motorfraude.domain.rule;

import java.util.List;

/** AND: todas as condições precisam ser verdadeiras. Para no primeiro falso (curto-circuito). */
public record AllOf(List<Condition> conditions) implements Condition {

    public AllOf {
        if (conditions == null || conditions.isEmpty()) throw new IllegalArgumentException("ALL_OF precisa de condições");
        conditions = List.copyOf(conditions);
    }

    @Override
    public boolean test(EvaluationContext ctx) {
        return conditions.stream().allMatch(c -> c.test(ctx));
    }

    @Override
    public boolean requiresState() {
        return conditions.stream().anyMatch(Condition::requiresState);
    }
}
