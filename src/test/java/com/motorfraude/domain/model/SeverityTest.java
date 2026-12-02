package com.motorfraude.domain.model;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SeverityTest {

    @ParameterizedTest
    @CsvSource({
            "0.0, ",
            "0.299, ",
            "0.3, LOW",
            "0.499, LOW",
            "0.5, MEDIUM",
            "0.7, HIGH",
            "0.899, HIGH",
            "0.9, CRITICAL",
            "1.0, CRITICAL"
    })
    void severidadePorFaixaDeScore(double score, Severity esperada) {
        assertThat(Severity.fromScore(score).orElse(null)).isEqualTo(esperada);
    }
}
