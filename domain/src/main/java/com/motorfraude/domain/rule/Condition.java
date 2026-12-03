package com.motorfraude.domain.rule;

public sealed interface Condition
        permits AmountAbove, Velocity, ProfileDeviation, Blocklist, ChannelIn, KnownDevice, AllOf, AnyOf, Not {

    boolean test(EvaluationContext ctx);

    boolean requiresState();
}
