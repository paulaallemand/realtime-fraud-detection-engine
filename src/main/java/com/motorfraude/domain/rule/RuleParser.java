package com.motorfraude.domain.rule;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.motorfraude.domain.model.Channel;
import com.motorfraude.domain.model.Money;

/**
 * Converte a DSL de regras (JSON já lido como Map) na árvore de {@link Condition}.
 *
 * <p>Roda uma vez, quando a regra é carregada, e não a cada evento: no caminho quente o motor
 * só percorre objetos já prontos. O domínio recebe Map e não depende de biblioteca de JSON.
 *
 * <p>Formato, um objeto por nó com o campo {@code type}:
 * <pre>
 * {"type":"AMOUNT_ABOVE","amount":"10000.00","currency":"BRL"}
 * {"type":"VELOCITY","minCount":5,"window":"PT2M"}
 * {"type":"PROFILE_DEVIATION","multiplier":"5","minHistory":5}
 * {"type":"BLOCKLIST","field":"MERCHANT","values":["m-1","m-2"]}
 * {"type":"CHANNEL_IN","channels":["ECOMMERCE"]}
 * {"type":"KNOWN_DEVICE"}
 * {"type":"ALL_OF","rules":[...]}  {"type":"ANY_OF","rules":[...]}  {"type":"NOT","rule":{...}}
 * </pre>
 *
 * <p>Proteções contra regra mal escrita derrubar o motor: profundidade máxima da árvore,
 * janela de velocidade limitada ao que o Redis guarda, e nenhum código arbitrário (só tipos
 * conhecidos; nada de script avaliado em tempo real).
 */
public class RuleParser {

    static final int MAX_DEPTH = 8;

    private final Duration maxWindow;

    /** @param maxWindow maior janela de velocidade aceita (o Redis só guarda isso por cliente). */
    public RuleParser(Duration maxWindow) {
        this.maxWindow = maxWindow;
    }

    public Condition parse(Map<String, ?> node) {
        return parse(node, 1);
    }

    private Condition parse(Map<String, ?> node, int depth) {
        if (depth > MAX_DEPTH) {
            throw new InvalidRuleException("regra aninhada demais (máximo " + MAX_DEPTH + " níveis)");
        }
        String type = text(node, "type");
        try {
            return switch (type) {
                case "AMOUNT_ABOVE" -> new AmountAbove(new Money(decimal(node, "amount"), text(node, "currency")));
                case "VELOCITY" -> velocity(node);
                case "PROFILE_DEVIATION" -> new ProfileDeviation(decimal(node, "multiplier"), integer(node, "minHistory"));
                case "BLOCKLIST" -> new Blocklist(Blocklist.Field.valueOf(text(node, "field")), strings(node, "values"));
                case "CHANNEL_IN" -> new ChannelIn(channels(node));
                case "KNOWN_DEVICE" -> new KnownDevice();
                case "ALL_OF" -> new AllOf(children(node, depth));
                case "ANY_OF" -> new AnyOf(children(node, depth));
                case "NOT" -> new Not(parse(map(node.get("rule"), "rule"), depth + 1));
                default -> throw new InvalidRuleException("tipo de regra desconhecido: " + type);
            };
        } catch (InvalidRuleException e) {
            throw e;
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new InvalidRuleException(type + ": " + e.getMessage(), e);
        }
    }

    private Velocity velocity(Map<String, ?> node) {
        Duration window;
        try {
            window = Duration.parse(text(node, "window"));
        } catch (DateTimeParseException e) {
            throw new InvalidRuleException("window deve ser uma duração ISO 8601, ex.: PT2M", e);
        }
        if (window.compareTo(maxWindow) > 0) {
            throw new InvalidRuleException("janela " + window + " maior que o máximo guardado no Redis (" + maxWindow + ")");
        }
        return new Velocity(integer(node, "minCount"), window);
    }

    private List<Condition> children(Map<String, ?> node, int depth) {
        Object raw = node.get("rules");
        if (!(raw instanceof Collection<?> list) || list.isEmpty()) {
            throw new InvalidRuleException(node.get("type") + " precisa de uma lista 'rules' não vazia");
        }
        List<Condition> out = new ArrayList<>();
        for (Object child : list) {
            out.add(parse(map(child, "rules[]"), depth + 1));
        }
        return out;
    }

    private static Set<Channel> channels(Map<String, ?> node) {
        Set<Channel> out = new HashSet<>();
        for (String s : strings(node, "channels")) {
            out.add(Channel.valueOf(s));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, ?> map(Object raw, String field) {
        if (raw instanceof Map<?, ?> m) return (Map<String, ?>) m;
        throw new InvalidRuleException("'" + field + "' deve ser um objeto");
    }

    private static String text(Map<String, ?> node, String field) {
        Object v = node.get(field);
        if (v == null || v.toString().isBlank()) throw new InvalidRuleException("campo obrigatório: " + field);
        return v.toString();
    }

    /** Aceita número ou string; string evita perda de precisão no JSON. */
    private static BigDecimal decimal(Map<String, ?> node, String field) {
        try {
            return new BigDecimal(text(node, field));
        } catch (NumberFormatException e) {
            throw new InvalidRuleException(field + " deve ser numérico", e);
        }
    }

    private static int integer(Map<String, ?> node, String field) {
        Object v = node.get(field);
        if (v instanceof Number n) return n.intValue();
        try {
            return Integer.parseInt(text(node, field));
        } catch (NumberFormatException e) {
            throw new InvalidRuleException(field + " deve ser inteiro", e);
        }
    }

    private static Set<String> strings(Map<String, ?> node, String field) {
        Object raw = node.get(field);
        if (!(raw instanceof Collection<?> list) || list.isEmpty()) {
            throw new InvalidRuleException(field + " deve ser uma lista não vazia");
        }
        Set<String> out = new HashSet<>();
        for (Object o : list) out.add(String.valueOf(o));
        return out;
    }
}
