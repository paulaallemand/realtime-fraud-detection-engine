package com.motorfraude;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.errors.TopicExistsException;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import com.motorfraude.domain.port.AlertRepository;
import com.motorfraude.infrastructure.metrics.FraudMetrics;
import com.motorfraude.infrastructure.notification.SimulatedPushChannel;

@SpringBootTest(properties = {
        "fraude.consumer.retry-initial=20ms",
        "fraude.consumer.retry-max=100ms",
        "fraude.consumer.max-retries=3"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
abstract class IntegrationTestBase {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @MockitoSpyBean(name = "kafkaTemplate")
    @SuppressWarnings("rawtypes")
    KafkaTemplate kafka;

    @MockitoSpyBean
    AlertRepository alerts;

    @MockitoSpyBean
    SimulatedPushChannel push;

    @MockitoSpyBean
    FraudMetrics metrics;

    static String evento(UUID id, String cliente, String valor, String moeda, String comerciante) {
        return """
                {"transactionId":"%s","customerId":"%s","amount":"%s","currency":"%s",
                 "merchantId":"%s","merchantCategory":"5411","channel":"PIX","timestamp":"%s"}
                """.formatted(id, cliente, valor, moeda, comerciante, Instant.now());
    }

    static String evento(String cliente, String valor, String comerciante) {
        return evento(UUID.randomUUID(), cliente, valor, "BRL", comerciante);
    }

    void publica(String topico, String chave, String valor) {
        try {
            kafka.send(topico, chave, valor).get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (ExecutionException e) {
            throw new IllegalStateException(e);
        }
    }

    long conta(String sql, Object parametro) {
        return jdbc.sql(sql).param(parametro).query(Long.class).single();
    }

    long alertasDoCliente(String cliente) {
        return conta("SELECT count(*) FROM alert WHERE customer_id = ?", cliente);
    }

    long alertasDaTransacao(UUID id) {
        return conta("SELECT count(*) FROM alert WHERE transaction_id = ?", id);
    }

    boolean chegouNaDlq(Predicate<String> esperado) throws Exception {
        Properties p = new Properties();
        p.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG,
                kafka.getProducerFactory().getConfigurationProperties().get(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG));
        p.put(ConsumerConfig.GROUP_ID_CONFIG, "teste-dlq-" + UUID.randomUUID());
        p.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        p.put(ConsumerConfig.METADATA_MAX_AGE_CONFIG, 1000);
        p.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        p.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        try (AdminClient admin = AdminClient.create(p)) {
            admin.createTopics(List.of(new NewTopic("transactions-dlq", 1, (short) 1))).all().get();
        } catch (ExecutionException e) {
            if (!(e.getCause() instanceof TopicExistsException)) {
                throw e;
            }
        }
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(p)) {
            consumer.subscribe(List.of("transactions-dlq"));
            long limite = System.currentTimeMillis() + 30_000;
            while (System.currentTimeMillis() < limite) {
                for (ConsumerRecord<String, String> r : consumer.poll(Duration.ofMillis(500))) {
                    if (esperado.test(r.value())) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    static void await(BooleanSupplier condicao) {
        long limite = System.currentTimeMillis() + 30_000;
        while (!condicao.getAsBoolean()) {
            if (System.currentTimeMillis() > limite) {
                throw new AssertionError("condição não ocorreu em 30 s");
            }
            pausa(200);
        }
    }

    static void pausa(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
