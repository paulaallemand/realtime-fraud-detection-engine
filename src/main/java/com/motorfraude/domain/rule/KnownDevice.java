package com.motorfraude.domain.rule;

public record KnownDevice() implements Condition {

    @Override
    public boolean test(EvaluationContext ctx) {
        return ctx.transaction().device().isPresent() && ctx.requireState().deviceKnown();
    }

    @Override
    public boolean requiresState() {
        return true;
    }
}
