package com.motorfraude;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doThrow;

import java.time.Instant;
import java.util.UUID;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import com.motorfraude.infrastructure.notification.SimulatedPushChannel;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class NotificationIntegrationTest {

    @Autowired
    KafkaTemplate<String, String> kafka;

    @Autowired
    JdbcClient jdbc;

    @MockitoSpyBean
    SimulatedPushChannel push;

    @Test
    void alertaCriticoVaiParaOsTresCanais() throws Exception {
        String cliente = "cli-ok-" + UUID.randomUUID();
        envia(cliente, "merchant-bloqueado-1");
        await(() -> enviados(cliente) == 3);
    }

    @Test
    void pushForaDoArNaoAtrasaOsOutrosCanais() throws Exception {
        String cliente = "cli-falha-" + UUID.randomUUID();
        doThrow(new IllegalStateException("push indisponível")).when(push).send(startsWith("cli-falha-"), anyString());
        envia(cliente, "merchant-bloqueado-1");
        await(() -> enviados(cliente) == 2 && tentativasPush(cliente) >= 1);
        assertThat(statusPush(cliente)).isEqualTo("PENDING");
    }

    private void envia(String cliente, String merchant) throws Exception {
        String evento = """
                {"transactionId":"%s","customerId":"%s","amount":"100.00","currency":"BRL",
                 "merchantId":"%s","merchantCategory":"5411","channel":"PIX","timestamp":"%s"}
                """.formatted(UUID.randomUUID(), cliente, merchant, Instant.now());
        kafka.send("transactions", cliente, evento).get();
    }

    private long enviados(String cliente) {
        return jdbc.sql("""
                        SELECT count(*) FROM outbox o JOIN alert a ON a.alert_id = o.alert_id
                        WHERE a.customer_id = ? AND o.status = 'SENT'
                        """).param(cliente).query(Long.class).single();
    }

    private long tentativasPush(String cliente) {
        return jdbc.sql("""
                        SELECT coalesce(max(o.attempts), 0) FROM outbox o JOIN alert a ON a.alert_id = o.alert_id
                        WHERE a.customer_id = ? AND o.channel = 'PUSH'
                        """).param(cliente).query(Long.class).single();
    }

    private String statusPush(String cliente) {
        return jdbc.sql("""
                        SELECT o.status FROM outbox o JOIN alert a ON a.alert_id = o.alert_id
                        WHERE a.customer_id = ? AND o.channel = 'PUSH'
                        """).param(cliente).query(String.class).single();
    }

    private static void await(Supplier<Boolean> condition) throws InterruptedException {
        long limite = System.currentTimeMillis() + 30_000;
        while (!condition.get()) {
            if (System.currentTimeMillis() > limite) {
                throw new AssertionError("condição não ocorreu em 30 s");
            }
            Thread.sleep(200);
        }
    }
}
