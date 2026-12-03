package com.motorfraude.domain.model;

public record RuleHit(String ruleId, int ruleVersion, double weight) {
}
