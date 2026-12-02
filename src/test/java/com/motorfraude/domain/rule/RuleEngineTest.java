package com.motorfraude.domain.rule;

import static com.motorfraude.domain.Fixtures.stateWithRecent;
import static com.motorfraude.domain.Fixtures.tx;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.motorfraude.domain.model.Channel;
import com.motorfraude.domain.model.Money;
import com.motorfraude.domain.model.Severity;

class RuleEngineTest {

    private final RuleEngine engine = new RuleEngine();

    private static RuleDefinition rule(String id, double weight, RuleMode mode, Condition c) {
        return new RuleDefinition(id, 1, id, mode, weight, c);
    }

    private static final Condition SEMPRE = new ChannelIn(Set.of(Channel.values()));
    private static final Condition NUNCA = new Not(SEMPRE);

    @Test
    void regraFracaSozinhaNaoGeraAlerta() {
        EvaluationResult r = engine.evaluate(List.of(rule("fraca", 0.2, RuleMode.ACTIVE, SEMPRE)),
                EvaluationContext.withoutState(tx("1")));
        assertThat(r.score()).isEqualTo(0.2);
        assertThat(r.isSuspicious()).isFalse();
    }

    @Test
    void pesosSomamEDefinemSeveridade() {
        EvaluationResult r = engine.evaluate(List.of(
                        rule("a", 0.4, RuleMode.ACTIVE, SEMPRE),
                        rule("b", 0.3, RuleMode.ACTIVE, SEMPRE),
                        rule("c", 0.9, RuleMode.ACTIVE, NUNCA)),
                EvaluationContext.withoutState(tx("1")));
        assertThat(r.score()).isEqualTo(0.7);
        assertThat(r.severity()).contains(Severity.HIGH);
        assertThat(r.hits()).extracting("ruleId").containsExactlyInAnyOrder("a", "b");
    }

    @Test
    void scoreLimitadoAUm() {
        EvaluationResult r = engine.evaluate(List.of(
                        rule("a", 0.9, RuleMode.ACTIVE, SEMPRE), rule("b", 0.9, RuleMode.ACTIVE, SEMPRE)),
                EvaluationContext.withoutState(tx("1")));
        assertThat(r.score()).isEqualTo(1.0);
        assertThat(r.severity()).contains(Severity.CRITICAL);
    }

    @Test
    void somaSemErroDePontoFlutuante() {
        // 0.1 + 0.2 em double dá 0.30000000000000004; o motor arredonda para 3 casas
        EvaluationResult r = engine.evaluate(List.of(
                        rule("a", 0.1, RuleMode.ACTIVE, SEMPRE), rule("b", 0.2, RuleMode.ACTIVE, SEMPRE)),
                EvaluationContext.withoutState(tx("1")));
        assertThat(r.score()).isEqualTo(0.3);
        assertThat(r.severity()).contains(Severity.LOW);
    }

    @Test
    void shadowNaoEntraNoScoreMasAparece() {
        EvaluationResult r = engine.evaluate(List.of(rule("nova", 0.9, RuleMode.SHADOW, SEMPRE)),
                EvaluationContext.withoutState(tx("1")));
        assertThat(r.score()).isZero();
        assertThat(r.isSuspicious()).isFalse();
        assertThat(r.shadowHits()).extracting("ruleId").containsExactly("nova");
    }

    @Test
    void desabilitadaNaoEAvaliada() {
        EvaluationResult r = engine.evaluate(List.of(rule("off", 0.9, RuleMode.DISABLED, SEMPRE)),
                EvaluationContext.withoutState(tx("1")));
        assertThat(r.hits()).isEmpty();
        assertThat(r.shadowHits()).isEmpty();
    }

    @Test
    void semEstadoPulaRegrasComEstadoEMarcaParcial() {
        EvaluationResult r = engine.evaluate(List.of(
                        rule("valor", 0.4, RuleMode.ACTIVE, new AmountAbove(Money.of("100", "BRL"))),
                        rule("velocidade", 0.5, RuleMode.ACTIVE, new Velocity(2, Duration.ofMinutes(1)))),
                EvaluationContext.withoutState(tx("500")));
        assertThat(r.hits()).extracting("ruleId").containsExactly("valor");
        assertThat(r.skipped()).containsExactly("velocidade");
        assertThat(r.isPartial()).isTrue();
        assertThat(r.severity()).contains(Severity.LOW);
    }

    @Test
    void comEstadoAvaliaTudo() {
        EvaluationResult r = engine.evaluate(List.of(
                        rule("velocidade", 0.5, RuleMode.ACTIVE, new Velocity(5, Duration.ofMinutes(2)))),
                EvaluationContext.withState(tx("10"), stateWithRecent(6, 10)));
        assertThat(r.isPartial()).isFalse();
        assertThat(r.severity()).contains(Severity.MEDIUM);
    }
}
