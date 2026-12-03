package com.motorfraude;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import com.motorfraude.domain.model.Alert;
import com.motorfraude.domain.port.AlertRepository;

@SpringBootTest(properties = {
        "fraude.consumer.retry-initial=20ms",
        "fraude.consumer.retry-max=100ms",
        "fraude.consumer.max-retries=3"
})
@Import(TestcontainersConfiguration.class)
class ConsumerRetryIntegrationTest {

    @Autowired
    KafkaTemplate<String, String> kafka;

    @Autowired
    JdbcClient jdbc;

    @MockitoSpyBean
    AlertRepository alerts;

    @Test
    void falhaPermanenteVaiParaDlqDepoisDoLimiteEAPartiçãoContinua() throws Exception {
        String veneno = "cli-veneno-" + UUID.randomUUID();
        AtomicInteger tentativas = new AtomicInteger();
        doAnswer(invocation -> {
            tentativas.incrementAndGet();
            throw new IllegalStateException("falha que nunca passa");
        }).when(alerts).saveWithOutbox(argThat((Alert a) -> a != null && a.customerId().equals(veneno)));

        String evento = evento(veneno);
        kafka.send("transactions", veneno, evento).get();
        String seguinte = "cli-seguinte-" + UUID.randomUUID();
        kafka.send("transactions", veneno, evento(seguinte)).get();

        assertThat(chegouNaDlq(evento)).isTrue();
        await(() -> alertas(seguinte) == 1);
        assertThat(tentativas.get()).isEqualTo(4);
    }

    @Test
    void bancoForaNaoMandaEventoParaDlq() throws Exception {
        String cliente = "cli-banco-" + UUID.randomUUID();
        AtomicInteger tentativas = new AtomicInteger();
        doAnswer(invocation -> {
            if (tentativas.incrementAndGet() <= 8) {
                throw new CannotGetJdbcConnectionException("banco indisponível");
            }
            return invocation.callRealMethod();
        }).when(alerts).saveWithOutbox(argThat((Alert a) -> a != null && a.customerId().equals(cliente)));

        kafka.send("transactions", cliente, evento(cliente)).get();

        await(() -> alertas(cliente) == 1);
        assertThat(tentativas.get()).isEqualTo(9);
    }

    private static String evento(String cliente) {
        return """
                {"transactionId":"%s","customerId":"%s","amount":"100.00","currency":"BRL",
                 "merchantId":"merchant-bloqueado-1","merchantCategory":"5411","channel":"PIX","timestamp":"%s"}
                """.formatted(UUID.randomUUID(), cliente, Instant.now());
    }

    private long alertas(String cliente) {
        return jdbc.sql("SELECT count(*) FROM alert WHERE customer_id = ?").param(cliente).query(Long.class).single();
    }

    private boolean chegouNaDlq(String valor) {
        Properties p = new Properties();
        p.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG,
                kafka.getProducerFactory().getConfigurationProperties().get(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG));
        p.put(ConsumerConfig.GROUP_ID_CONFIG, "teste-retry-" + UUID.randomUUID());
        p.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        p.put(ConsumerConfig.METADATA_MAX_AGE_CONFIG, 1000);
        p.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        p.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(p)) {
            consumer.subscribe(List.of("transactions-dlq"));
            long limite = System.currentTimeMillis() + 30_000;
            while (System.currentTimeMillis() < limite) {
                for (ConsumerRecord<String, String> r : consumer.poll(Duration.ofMillis(500))) {
                    if (valor.equals(r.value())) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long limite = System.currentTimeMillis() + 30_000;
        while (!condition.getAsBoolean()) {
            if (System.currentTimeMillis() > limite) {
                throw new AssertionError("condição não ocorreu em 30 s");
            }
            Thread.sleep(200);
        }
    }
}
