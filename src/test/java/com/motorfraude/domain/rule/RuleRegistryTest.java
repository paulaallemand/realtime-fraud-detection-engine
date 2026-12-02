package com.motorfraude.domain.rule;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;

import org.junit.jupiter.api.Test;

import com.motorfraude.domain.model.Channel;

class RuleRegistryTest {

    private static RuleDefinition v(int version, RuleMode mode) {
        return new RuleDefinition("r", version, "r", mode, 0.5, new ChannelIn(Set.of(Channel.PIX)));
    }

    @Test
    void versaoNovaSubstitui() {
        RuleRegistry registry = new RuleRegistry();
        registry.apply(v(1, RuleMode.SHADOW));
        assertThat(registry.apply(v(2, RuleMode.ACTIVE))).isTrue();
        assertThat(registry.all()).containsExactly(v(2, RuleMode.ACTIVE));
    }

    @Test
    void versaoAntigaOuRepetidaEIgnorada() {
        RuleRegistry registry = new RuleRegistry();
        registry.apply(v(2, RuleMode.ACTIVE));
        assertThat(registry.apply(v(1, RuleMode.DISABLED))).isFalse(); // chegou fora de ordem
        assertThat(registry.apply(v(2, RuleMode.DISABLED))).isFalse(); // mesma versão
        assertThat(registry.all()).containsExactly(v(2, RuleMode.ACTIVE));
    }
}
