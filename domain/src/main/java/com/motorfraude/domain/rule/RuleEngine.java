package com.motorfraude.domain.rule;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import com.motorfraude.domain.model.RuleHit;
import com.motorfraude.domain.model.Severity;

public class RuleEngine {

    public EvaluationResult evaluate(Collection<RuleDefinition> rules, EvaluationContext ctx) {
        List<RuleHit> hits = new ArrayList<>();
        List<RuleHit> shadowHits = new ArrayList<>();
        List<String> skipped = new ArrayList<>();

        for (RuleDefinition rule : rules) {
            if (rule.mode() == RuleMode.DISABLED) {
                continue;
            }
            if (rule.condition().requiresState() && ctx.state().isEmpty()) {
                skipped.add(rule.id());
                continue;
            }
            boolean matched;
            try {
                matched = rule.condition().test(ctx);
            } catch (RuntimeException e) {
                skipped.add(rule.id());
                continue;
            }
            if (matched) {
                RuleHit hit = new RuleHit(rule.id(), rule.version(), rule.weight());
                (rule.mode() == RuleMode.ACTIVE ? hits : shadowHits).add(hit);
            }
        }

        double score = Math.min(1.0, hits.stream().mapToDouble(RuleHit::weight).sum());
        score = Math.round(score * 1000) / 1000.0;
        return new EvaluationResult(hits, shadowHits, skipped, score, Severity.fromScore(score));
    }
}
