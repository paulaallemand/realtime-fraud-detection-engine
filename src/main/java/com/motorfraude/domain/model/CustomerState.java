package com.motorfraude.domain.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Estado de curto prazo do cliente, lido do Redis antes de avaliar as regras.
 *
 * @param recentTimestamps momentos das transações do cliente dentro da maior janela configurada,
 *                         já incluindo a transação atual.
 * @param historyCount     quantas transações o perfil tinha ANTES da atual.
 * @param historySum       soma dos valores dessas transações.
 * @param deviceKnown      se o dispositivo da transação atual já tinha sido visto para este cliente.
 */
public record CustomerState(List<Instant> recentTimestamps, long historyCount, BigDecimal historySum,
                            boolean deviceKnown) {

    public CustomerState {
        recentTimestamps = List.copyOf(recentTimestamps);
    }

    /** Quantas transações caíram no intervalo (reference - window, reference]. */
    public long countWithin(Duration window, Instant reference) {
        Instant from = reference.minus(window);
        return recentTimestamps.stream().filter(t -> t.isAfter(from) && !t.isAfter(reference)).count();
    }

    public Optional<BigDecimal> averageAmount() {
        if (historyCount == 0) return Optional.empty();
        return Optional.of(historySum.divide(BigDecimal.valueOf(historyCount), Money.SCALE, RoundingMode.HALF_EVEN));
    }
}
