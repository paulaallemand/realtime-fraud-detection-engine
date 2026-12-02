package com.motorfraude.domain.model;

import java.util.Optional;

/**
 * Severidade do alerta, derivada do score consolidado.
 *
 * <p>Os limites são o ponto de partida documentado em docs/regras.md; em produção seriam
 * calibrados com o feedback do time antifraude (alerta confirmado ou falso positivo).
 */
public enum Severity {
    LOW(0.3), MEDIUM(0.5), HIGH(0.7), CRITICAL(0.9);

    /** Abaixo deste score não nasce alerta. */
    public static final double ALERT_THRESHOLD = 0.3;

    private final double minScore;

    Severity(double minScore) {
        this.minScore = minScore;
    }

    public double minScore() {
        return minScore;
    }

    /** Severidade para um score, ou vazio se o score não chega a gerar alerta. */
    public static Optional<Severity> fromScore(double score) {
        Severity result = null;
        for (Severity s : values()) {
            if (score >= s.minScore) {
                result = s;
            }
        }
        return Optional.ofNullable(result);
    }
}
