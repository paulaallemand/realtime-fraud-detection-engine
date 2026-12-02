package com.motorfraude.domain.rule;

import java.util.Objects;

/**
 * Uma regra como dado: identidade, versão, modo, peso e a árvore de condições.
 * O peso é a contribuição da regra para o score (0 a 1).
 */
public record RuleDefinition(String id, int version, String name, RuleMode mode, double weight, Condition condition) {

    public RuleDefinition {
        if (id == null || !id.matches("^[a-z0-9][a-z0-9-]{0,99}$")) {
            throw new InvalidRuleException("id da regra deve ter letras minúsculas, números e hífen: " + id);
        }
        if (version < 1) throw new InvalidRuleException("versão deve ser >= 1");
        if (name == null || name.isBlank()) throw new InvalidRuleException("nome é obrigatório");
        Objects.requireNonNull(mode, "mode");
        if (weight <= 0 || weight > 1) throw new InvalidRuleException("peso deve estar em (0, 1]: " + weight);
        Objects.requireNonNull(condition, "condition");
    }

    public RuleDefinition withMode(RuleMode newMode, int newVersion) {
        return new RuleDefinition(id, newVersion, name, newMode, weight, condition);
    }
}
