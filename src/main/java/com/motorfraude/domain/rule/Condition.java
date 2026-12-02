package com.motorfraude.domain.rule;

/**
 * Uma condição de regra. Padrões Strategy + Composite: cada tipo de condição implementa esta
 * interface, e {@link AllOf}, {@link AnyOf} e {@link Not} também a implementam, contendo outras
 * condições. Isso forma uma árvore avaliada recursivamente.
 *
 * <p>Princípio Aberto/Fechado: um tipo novo de regra é uma classe nova mais uma linha no
 * {@link RuleParser}; o motor não muda.
 */
public sealed interface Condition
        permits AmountAbove, Velocity, ProfileDeviation, Blocklist, ChannelIn, KnownDevice, AllOf, AnyOf, Not {

    boolean test(EvaluationContext ctx);

    /** True se a condição precisa do estado do cliente (Redis). Sem estado, a regra é pulada. */
    boolean requiresState();
}
