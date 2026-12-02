package com.motorfraude.domain.rule;

import java.util.List;
import java.util.Optional;

import com.motorfraude.domain.model.RuleHit;
import com.motorfraude.domain.model.Severity;

/**
 * Resultado da avaliação de uma transação.
 *
 * @param hits       regras ativas que dispararam (entram no score).
 * @param shadowHits regras em modo shadow que teriam disparado (só métricas).
 * @param skipped    regras que não puderam ser avaliadas (precisavam de estado indisponível ou falharam).
 * @param score      soma dos pesos das regras ativas que dispararam, limitada a 1.
 * @param severity   severidade correspondente ao score; vazia se não gera alerta.
 */
public record EvaluationResult(List<RuleHit> hits, List<RuleHit> shadowHits, List<String> skipped,
                               double score, Optional<Severity> severity) {

    public EvaluationResult {
        hits = List.copyOf(hits);
        shadowHits = List.copyOf(shadowHits);
        skipped = List.copyOf(skipped);
    }

    public boolean isSuspicious() {
        return severity.isPresent();
    }

    /** Avaliação parcial: alguma regra ficou de fora. O alerta registra isso. */
    public boolean isPartial() {
        return !skipped.isEmpty();
    }
}
