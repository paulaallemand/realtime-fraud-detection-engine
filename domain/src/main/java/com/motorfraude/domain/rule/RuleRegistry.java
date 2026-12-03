package com.motorfraude.domain.rule;

import java.util.Collection;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

public class RuleRegistry {

    private final ConcurrentHashMap<String, RuleDefinition> rules = new ConcurrentHashMap<>();

    public boolean apply(RuleDefinition incoming) {
        boolean[] applied = {false};
        rules.compute(incoming.id(), (id, current) -> {
            if (current == null || incoming.version() > current.version()) {
                applied[0] = true;
                return incoming;
            }
            return current;
        });
        return applied[0];
    }

    public Collection<RuleDefinition> all() {
        return List.copyOf(rules.values());
    }

    public int size() {
        return rules.size();
    }
}
