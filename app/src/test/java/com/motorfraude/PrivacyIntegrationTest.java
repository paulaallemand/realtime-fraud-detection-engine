package com.motorfraude;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

import com.motorfraude.infrastructure.privacy.RetentionJob;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class PrivacyIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    RetentionJob retention;

    @Test
    void apiRecusaCpfComoIdentificadorSemDevolverOValor() throws Exception {
        String evento = """
                {"transactionId":"%s","customerId":"529.982.247-25","amount":"10.00","currency":"BRL",
                 "merchantId":"m-1","merchantCategory":"5411","channel":"PIX","timestamp":"%s"}
                """.formatted(UUID.randomUUID(), Instant.now());

        mvc.perform(post("/api/v1/transactions")
                        .header("X-Client-Id", "pix-gateway")
                        .header("X-API-Key", "dev-pix-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(evento))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("529"))));
    }

    @Test
    void logSaiMascarado(CapturedOutput saida) {
        LoggerFactory.getLogger("teste").warn("falha para {}", "529.982.247-25",
                new IllegalStateException("cartão 4111111111111111 recusado"));

        assertThat(saida.getOut())
                .contains("falha para [cpf]", "cartão [cartão] recusado")
                .doesNotContain("529.982.247-25", "4111111111111111");
    }

    @Test
    void retencaoApagaSoOQuePassouDoPrazo() {
        UUID antigo = alerta(Instant.now().minus(2000, ChronoUnit.DAYS), "SENT");
        UUID recente = alerta(Instant.now(), "SENT");
        UUID pendente = alerta(Instant.now().minus(2000, ChronoUnit.DAYS), "PENDING");

        retention.purge();

        assertThat(existe(antigo)).isFalse();
        assertThat(existe(recente)).isTrue();
        assertThat(existe(pendente)).isTrue();
    }

    private UUID alerta(Instant quando, String situacao) {
        UUID id = UUID.randomUUID();
        OffsetDateTime data = OffsetDateTime.ofInstant(quando, ZoneOffset.UTC);
        jdbc.sql("""
                        INSERT INTO alert (alert_id, transaction_id, customer_id, score, severity, partial, rule_hits,
                                           transaction_timestamp, created_at)
                        VALUES (:id, :tx, 'cli-retencao', 0.4, 'LOW', false, '[]', :data, :data)
                        """)
                .param("id", id).param("tx", UUID.randomUUID()).param("data", data).update();
        jdbc.sql("""
                        INSERT INTO outbox (alert_id, channel, payload, status, next_attempt_at, sent_at)
                        VALUES (:id, 'ARQUIVO', '{}', :situacao, now() + interval '1 day', :data)
                        """)
                .param("id", id).param("situacao", situacao).param("data", data).update();
        return id;
    }

    private boolean existe(UUID id) {
        return jdbc.sql("SELECT count(*) FROM alert WHERE alert_id = ?").param(id).query(Long.class).single() == 1;
    }
}
