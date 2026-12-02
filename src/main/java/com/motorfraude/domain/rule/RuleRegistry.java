package com.motorfraude.domain.rule;

import java.util.Collection;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Regras vigentes, em memória, nesta instância do motor.
 *
 * <p>Recebe atualizações de duas fontes: a carga inicial do Postgres e o tópico compactado
 * {@code rules}. Por isso só aceita versão maior que a atual: a mesma versão pode chegar
 * duas vezes, ou fora de ordem, e o resultado é o mesmo (atualização idempotente).
 *
 * <p>Consistência eventual: por alguns segundos, instâncias diferentes podem ter versões
 * diferentes de uma regra. Cada alerta grava a versão que usou, então dá para auditar.
 */
public class RuleRegistry {

    private final ConcurrentHashMap<String, RuleDefinition> rules = new ConcurrentHashMap<>();

    /** @return true se a definição foi aplicada (versão nova). */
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
