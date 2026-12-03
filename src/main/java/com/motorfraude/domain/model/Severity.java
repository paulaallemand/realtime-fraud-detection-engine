package com.motorfraude.domain.model;

import java.util.Optional;

public enum Severity {
    LOW(0.3), MEDIUM(0.5), HIGH(0.7), CRITICAL(0.9);

    public static final double ALERT_THRESHOLD = 0.3;

    private final double minScore;

    Severity(double minScore) {
        this.minScore = minScore;
    }

    public double minScore() {
        return minScore;
    }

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
