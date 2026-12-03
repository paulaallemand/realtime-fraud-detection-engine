package com.motorfraude.infrastructure.rules;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import com.motorfraude.domain.rule.RuleDefinition;
import com.motorfraude.domain.rule.RuleMode;
import com.motorfraude.domain.rule.RuleParser;
import com.motorfraude.domain.rule.RuleRegistry;

import tools.jackson.databind.ObjectMapper;

/**
 * Mantém o registro de regras desta instância atualizado.
 * <ol>
 *   <li>Na subida, carrega a versão mais nova de cada regra do Postgres.</li>
 *   <li>Depois, consome o tópico compactado {@code rules}. Cada instância usa seu próprio
 *       consumer group e lê o tópico do início, então todas chegam ao mesmo estado.</li>
 * </ol>
 * Regra inválida é logada e ignorada: a versão anterior continua valendo.
 */
@Component
public class RuleSync {

    private static final Logger log = LoggerFactory.getLogger(RuleSync.class);

    private final JdbcClient jdbc;
    private final RuleRegistry registry;
    private final RuleParser parser;
    private final ObjectMapper json;

    public RuleSync(JdbcClient jdbc, RuleRegistry registry, RuleParser parser, ObjectMapper json) {
        this.jdbc = jdbc;
        this.registry = registry;
        this.parser = parser;
        this.json = json;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void loadFromDatabase() {
        jdbc.sql("""
                        SELECT DISTINCT ON (rule_id) rule_id, version, name, mode, weight, condition::text AS condition
                        FROM rule_version
                        ORDER BY rule_id, version DESC
                        """)
                .query((rs, row) -> new RuleDocument(rs.getString("rule_id"), rs.getInt("version"),
                        rs.getString("name"), rs.getString("mode"), rs.getDouble("weight"),
                        conditionOf(rs.getString("condition"))))
                .list()
                .forEach(this::apply);
    }

    @KafkaListener(topics = "${fraude.topics.rules}", groupId = "motor-rules-#{T(java.util.UUID).randomUUID()}")
    public void onRule(String payload) {
        apply(json.readValue(payload, RuleDocument.class));
    }

    private void apply(RuleDocument doc) {
        try {
            registry.apply(new RuleDefinition(doc.id(), doc.version(), doc.name(),
                    RuleMode.valueOf(doc.mode()), doc.weight(), parser.parse(doc.condition())));
        } catch (RuntimeException e) {
            log.warn("regra {} v{} ignorada: {}", doc.id(), doc.version(), e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> conditionOf(String text) {
        return json.readValue(text, Map.class);
    }

    /** Formato da mensagem do tópico {@code rules} (e da linha de rule_version). */
    public record RuleDocument(String id, int version, String name, String mode, double weight,
                               Map<String, Object> condition) {
    }
}
