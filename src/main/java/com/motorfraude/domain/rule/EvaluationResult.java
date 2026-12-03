package com.motorfraude.domain.rule;

import java.util.List;
import java.util.Optional;

import com.motorfraude.domain.model.RuleHit;
import com.motorfraude.domain.model.Severity;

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

    public boolean isPartial() {
        return !skipped.isEmpty();
    }
}
