package com.motorfraude.domain.rule;

/**
 * Dispositivo conhecido: o dispositivo da transação já foi usado antes por este cliente.
 * Sozinha não indica fraude; o uso típico é negada, dentro de uma composta
 * ("valor alto E dispositivo NÃO conhecido"). Sem deviceId, conta como não conhecido.
 */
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
