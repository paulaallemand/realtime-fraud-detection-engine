package com.motorfraude.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void escalaNormalizadaFazDezIgualADezVirgulaZeroZero() {
        assertThat(Money.of("10", "BRL")).isEqualTo(Money.of("10.00", "BRL"));
    }

    @Test
    void naoPerdePrecisaoComoDouble() {
        // Em double, 0.1 + 0.2 = 0.30000000000000004
        Money soma = new Money(Money.of("0.1", "BRL").amount().add(Money.of("0.2", "BRL").amount()), "BRL");
        assertThat(soma).isEqualTo(Money.of("0.3", "BRL"));
    }

    @Test
    void recusaValorNegativoEMoedaInvalida() {
        assertThatThrownBy(() -> Money.of("-1", "BRL")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Money.of("1", "real")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void naoComparaMoedasDiferentes() {
        assertThatThrownBy(() -> Money.of("1", "BRL").compareTo(Money.of("1", "USD")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
