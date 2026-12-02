package com.motorfraude.domain.model;

/**
 * Uma regra que disparou: qual, em que versão e com que peso.
 * Fica gravada no alerta para explicar a decisão (LGPD, art. 20: revisão de decisão automatizada).
 */
public record RuleHit(String ruleId, int ruleVersion, double weight) {
}
