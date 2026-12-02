package com.motorfraude.domain.rule;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import com.motorfraude.domain.model.RuleHit;
import com.motorfraude.domain.model.Severity;

/**
 * Avalia as regras sobre uma transação e calcula o score ponderado.
 *
 * <p>Score ponderado em vez de "bateu uma regra, alerta": cada regra contribui com seu peso e a
 * soma (limitada a 1) define a severidade. Uma regra fraca sozinha não gera alerta; várias juntas
 * geram. É a primeira defesa contra falso positivo.
 *
 * <p>Custo: O(n) no número de nós das árvores, com curto-circuito em AND e OR. Tudo em memória.
 *
 * <p>Degradação: sem estado do cliente, regras que dependem dele são puladas e o resultado sai
 * parcial. Uma regra que lança exceção também é pulada: uma regra com bug não derruba o motor.
 */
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
        // Arredonda para 3 casas para não depender de erro de ponto flutuante na soma (0,1 + 0,2).
        score = Math.round(score * 1000) / 1000.0;
        return new EvaluationResult(hits, shadowHits, skipped, score, Severity.fromScore(score));
    }
}
