package com.motorfraude;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.KafkaTemplate;

import io.micrometer.core.instrument.MeterRegistry;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class MetricsIntegrationTest {

    @Autowired
    KafkaTemplate<String, String> kafka;

    @Autowired
    MeterRegistry meters;

    @Test
    void alertaCriadoContaUmaVezPorSeveridadeMesmoComReentrega() throws Exception {
        double antes = alertas("LOW");
        String cliente = "cli-metrica-" + UUID.randomUUID();
        String evento = """
                {"transactionId":"%s","customerId":"%s","amount":"15000.00","currency":"BRL",
                 "merchantId":"m-metrica","merchantCategory":"5411","channel":"PIX","timestamp":"%s"}
                """.formatted(UUID.randomUUID(), cliente, Instant.now());
        kafka.send("transactions", cliente, evento).get();
        kafka.send("transactions", cliente, evento).get();
        await(() -> alertas("LOW") > antes);

        double lixoAntes = naDlq("transactions-dlq");
        kafka.send("transactions", cliente, "{nao-e-json").get();
        await(() -> naDlq("transactions-dlq") > lixoAntes);

        assertThat(alertas("LOW") - antes).isEqualTo(1);
        await(() -> meters.get("fraud.outbox.pending").gauge().value() == 0);
    }

    private double alertas(String severidade) {
        return meters.get("fraud.alerts").tag("severity", severidade).counter().count();
    }

    private double naDlq(String topico) {
        return meters.get("fraud.dlq.messages").tag("topic", topico).counter().count();
    }

    private static void await(BooleanSupplier condicao) throws InterruptedException {
        long limite = System.currentTimeMillis() + 30_000;
        while (!condicao.getAsBoolean()) {
            if (System.currentTimeMillis() > limite) {
                throw new AssertionError("condição não ocorreu em 30 s");
            }
            Thread.sleep(200);
        }
    }
}
