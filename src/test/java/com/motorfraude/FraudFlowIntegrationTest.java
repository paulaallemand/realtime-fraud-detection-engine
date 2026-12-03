package com.motorfraude;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.web.servlet.MockMvc;


/**
 * Fluxo ponta a ponta com Kafka, Redis e Postgres reais (Testcontainers).
 * Prova: evento suspeito vira alerta, reentrega não duplica, o outbox é enviado e a API responde 202.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class FraudFlowIntegrationTest {

    private static final String TRANSACTIONS = "transactions";

    @Autowired
    KafkaTemplate<String, String> kafka;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    MockMvc mvc;

    @Test
    void transacaoSuspeitaViraUmAlertaMesmoComReentrega() throws Exception {
        UUID id = UUID.randomUUID();
        String evento = evento(id, "cliente-it-" + id, "15000.00");

        kafka.send(TRANSACTIONS, "cliente-it", evento).get();
        kafka.send(TRANSACTIONS, "cliente-it", evento).get(); // reentrega do mesmo evento

        await(() -> count("SELECT count(*) FROM alert WHERE transaction_id = ?", id) == 1);
        await(() -> count("""
                SELECT count(*) FROM outbox o JOIN alert a ON a.alert_id = o.alert_id
                WHERE a.transaction_id = ? AND o.status = 'SENT'
                """, id) == 1);
        assertThat(count("SELECT count(*) FROM alert WHERE transaction_id = ?", id)).isEqualTo(1);
    }

    @Test
    void apiRestAceitaEDepoisGeraAlerta() throws Exception {
        UUID id = UUID.randomUUID();
        mvc.perform(post("/api/v1/transactions")
                        .header("X-Client-Id", "it-rest")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(evento(id, "cliente-rest-" + id, "20000.00")))
                .andExpect(status().isAccepted());

        await(() -> count("SELECT count(*) FROM alert WHERE transaction_id = ?", id) == 1);
    }

    @Test
    void apiRestRecusaMoedaInvalida() throws Exception {
        String ruim = evento(UUID.randomUUID(), "c", "10.00").replace("\"BRL\"", "\"real\"");
        mvc.perform(post("/api/v1/transactions")
                        .header("X-Client-Id", "it-rest")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ruim))
                .andExpect(status().isBadRequest());
    }

    private static String evento(UUID id, String customerId, String amount) {
        return """
                {"transactionId":"%s","customerId":"%s","amount":"%s","currency":"BRL",
                 "merchantId":"m-it","merchantCategory":"5411","channel":"PIX",
                 "timestamp":"%s"}
                """.formatted(id, customerId, amount, Instant.now());
    }

    private long count(String sql, UUID id) {
        return jdbc.sql(sql).param(id).query(Long.class).single();
    }

    /** Espera a condição ficar verdadeira por até 20 s; o processamento é assíncrono. */
    private static void await(Supplier<Boolean> condition) throws InterruptedException {
        long limite = System.currentTimeMillis() + 20_000;
        while (!condition.get()) {
            if (System.currentTimeMillis() > limite) {
                throw new AssertionError("condição não ocorreu em 20 s");
            }
            Thread.sleep(200);
        }
    }
}
