package com.motorfraude;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.function.Supplier;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.errors.TopicExistsException;
import org.apache.kafka.common.serialization.StringDeserializer;
import java.util.concurrent.ExecutionException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Três provas com o motor de pé, no mesmo contexto dos outros testes de integração:
 * <ul>
 *   <li>velocidade: 5 transações do mesmo cliente em 2 minutos disparam a regra com estado do Redis;</li>
 *   <li>DLQ: um evento inválido vai para transactions-dlq e a partição continua andando;</li>
 *   <li>recarga de regras: uma versão nova publicada no tópico rules vale sem reiniciar.</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class RulesAndDlqIntegrationTest {

    @Autowired
    KafkaTemplate<String, String> kafka;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    MockMvc mvc;

    @Test
    void cincoTransacoesEmDoisMinutosDisparamVelocidade() throws Exception {
        String cliente = "cli-vel-" + UUID.randomUUID();
        for (int i = 0; i < 5; i++) {
            kafka.send("transactions", cliente, evento(UUID.randomUUID(), cliente, "10.00")).get();
        }
        await(() -> jdbc.sql("SELECT count(*) FROM alert WHERE customer_id = ?")
                .param(cliente).query(Long.class).single() == 1);

        String ruleHits = jdbc.sql("SELECT rule_hits::text FROM alert WHERE customer_id = ?")
                .param(cliente).query(String.class).single();
        assertThat(ruleHits).contains("velocidade-2min");
    }

    @Test
    void eventoInvalidoVaiParaDlqEAPartiçãoContinuaAndando() throws Exception {
        criaTopicoDlq();
        String lixo = "{nao-e-json-" + UUID.randomUUID() + "}";
        kafka.send("transactions", "cli-dlq", lixo).get();
        assertThat(esperaNaDlq(lixo)).as("evento inválido na DLQ").isTrue();

        UUID id = UUID.randomUUID();
        kafka.send("transactions", "cli-dlq", evento(id, "cli-dlq", "15000.00")).get();
        await(() -> alertasDaTransacao(id) == 1);
    }

    @Test
    void versaoNovaDeRegraValeSemReiniciar() throws Exception {
        String regraV2 = """
                {"id":"valor-alto","version":2,"name":"Valor acima de R$ 100 (teste)","mode":"ACTIVE",
                 "weight":0.4,"condition":{"type":"AMOUNT_ABOVE","amount":"100","currency":"BRL"}}
                """;
        kafka.send("rules", "valor-alto", regraV2).get();

        // A instância aplica a versão nova em segundos. Transações de R$ 150 só disparam
        // "valor-alto" na versão 2 (o limite da v1 é R$ 10.000); repete até a versão aparecer.
        await(() -> {
            UUID tentativa = UUID.randomUUID();
            try {
                kafka.send("transactions", "cli-regra", evento(tentativa, "cli-regra", "150.00")).get();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            sleep(1000);
            return jdbc.sql("""
                            SELECT count(*) FROM alert
                            WHERE transaction_id = ? AND rule_hits @> '[{"ruleId":"valor-alto","ruleVersion":2}]'::jsonb
                            """)
                    .param(tentativa).query(Long.class).single() == 1;
        });
    }

    /** Cria o tópico de DLQ (em produção o script de tópicos faz isso). */
    private void criaTopicoDlq() throws Exception {
        try (AdminClient admin = AdminClient.create(consumerProps())) {
            try {
                admin.createTopics(List.of(new NewTopic("transactions-dlq", 1, (short) 1))).all().get();
            } catch (ExecutionException e) {
                if (!(e.getCause() instanceof TopicExistsException)) throw e;
            }
        }
    }

    private boolean esperaNaDlq(String valorEsperado) throws Exception {
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(consumerProps())) {
            consumer.subscribe(List.of("transactions-dlq"));
            long limite = System.currentTimeMillis() + 20_000;
            while (System.currentTimeMillis() < limite) {
                for (ConsumerRecord<String, String> r : consumer.poll(Duration.ofMillis(500))) {
                    if (valorEsperado.equals(r.value())) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    private long alertasDaTransacao(UUID id) {
        return jdbc.sql("SELECT count(*) FROM alert WHERE transaction_id = ?").param(id).query(Long.class).single();
    }

    private static String evento(UUID id, String cliente, String valor) {
        return """
                {"transactionId":"%s","customerId":"%s","amount":"%s","currency":"BRL",
                 "merchantId":"m-regra","merchantCategory":"5411","channel":"PIX",
                 "timestamp":"%s"}
                """.formatted(id, cliente, valor, Instant.now());
    }

    private Properties consumerProps() {
        Properties p = new Properties();
        // Usa o endereço real do broker de teste (o Testcontainers muda a porta), não o do application.yml.
        p.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG,
                kafka.getProducerFactory().getConfigurationProperties().get(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG));
        p.put(ConsumerConfig.GROUP_ID_CONFIG, "teste-dlq-" + UUID.randomUUID());
        p.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        p.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        p.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        return p;
    }

    private static void await(Supplier<Boolean> condicao) {
        long limite = System.currentTimeMillis() + 30_000;
        while (!condicao.get()) {
            if (System.currentTimeMillis() > limite) {
                throw new AssertionError("condição não ocorreu em 30 s");
            }
            sleep(300);
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
