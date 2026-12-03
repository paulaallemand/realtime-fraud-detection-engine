package com.motorfraude.domain.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public record CustomerState(List<Instant> recentTimestamps, long historyCount, BigDecimal historySum,
                            boolean deviceKnown) {

    public CustomerState {
        recentTimestamps = List.copyOf(recentTimestamps);
    }

    public long countWithin(Duration window, Instant reference) {
        Instant from = reference.minus(window);
        return recentTimestamps.stream().filter(t -> t.isAfter(from) && !t.isAfter(reference)).count();
    }

    public Optional<BigDecimal> averageAmount() {
        if (historyCount == 0) return Optional.empty();
        return Optional.of(historySum.divide(BigDecimal.valueOf(historyCount), Money.SCALE, RoundingMode.HALF_EVEN));
    }
}
