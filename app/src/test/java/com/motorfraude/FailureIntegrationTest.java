package com.motorfraude;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.motorfraude.domain.model.Alert;
import com.motorfraude.infrastructure.outbox.OutboxStore;

import io.micrometer.core.instrument.MeterRegistry;

class FailureIntegrationTest extends IntegrationTestBase {

    @Autowired
    OutboxStore store;

    @Autowired
    PlatformTransactionManager transactionManager;

    @Autowired
    MeterRegistry meters;

    @Test
    void eventoInvalidoVaiParaDlqSemDadoPessoalEAPartiçãoContinua() throws Exception {
        double antes = meters.get("fraud.dlq.messages").tag("topic", "transactions-dlq").counter().count();
        String lixo = "{nao-e-json-" + UUID.randomUUID();
        String comCpf = evento("529.982.247-25", "10.00", "m-dlq-cpf");
        UUID seguinte = UUID.randomUUID();

        publica("transactions", "cli-dlq", lixo);
        publica("transactions", "cli-dlq", comCpf);
        publica("transactions", "cli-dlq", evento(seguinte, "cli-dlq", "15000.00", "BRL", "m-dlq"));

        await(() -> alertasDaTransacao(seguinte) == 1);
        assertThat(chegouNaDlq(lixo::equals)).isTrue();
        assertThat(chegouNaDlq(comCpf.replace("529.982.247-25", "[cpf]")::equals)).isTrue();
        assertThat(meters.get("fraud.dlq.messages").tag("topic", "transactions-dlq").counter().count() - antes)
                .isEqualTo(2);
    }

    @Test
    void falhaPermanenteVaiParaDlqDepoisDoLimiteEAPartiçãoContinua() throws Exception {
        String veneno = "cli-veneno-" + UUID.randomUUID();
        AtomicInteger tentativas = new AtomicInteger();
        doAnswer(invocation -> {
            tentativas.incrementAndGet();
            throw new IllegalStateException("falha que nunca passa");
        }).when(alerts).saveWithOutbox(argThat((Alert a) -> a != null && a.customerId().equals(veneno)));
        String evento = evento(veneno, "100.00", "merchant-bloqueado-1");
        String seguinte = "cli-seguinte-" + UUID.randomUUID();

        publica("transactions", veneno, evento);
        publica("transactions", veneno, evento(seguinte, "100.00", "merchant-bloqueado-1"));

        assertThat(chegouNaDlq(evento::equals)).isTrue();
        await(() -> alertasDoCliente(seguinte) == 1);
        assertThat(tentativas).hasValue(4);
    }

    @Test
    void bancoForaNaoMandaEventoParaDlq() {
        String cliente = "cli-banco-" + UUID.randomUUID();
        AtomicInteger tentativas = new AtomicInteger();
        doAnswer(invocation -> {
            if (tentativas.incrementAndGet() <= 8) {
                throw new CannotGetJdbcConnectionException("banco indisponível");
            }
            return invocation.callRealMethod();
        }).when(alerts).saveWithOutbox(argThat((Alert a) -> a != null && a.customerId().equals(cliente)));

        publica("transactions", cliente, evento(cliente, "100.00", "merchant-bloqueado-1"));

        await(() -> alertasDoCliente(cliente) == 1);
        assertThat(tentativas).hasValue(9);
    }

    @Test
    void alertaSoMorreDepoisQueOKafkaConfirmaADlq() {
        String cliente = "cli-morto-" + UUID.randomUUID();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            alerts.saveWithOutbox(Alertas.leve(cliente));
            jdbc.sql("""
                    UPDATE outbox SET next_attempt_at = now() + interval '1 hour'
                    WHERE alert_id IN (SELECT alert_id FROM alert WHERE customer_id = ?)
                    """).param(cliente).update();
        });
        long id = conta("SELECT o.id FROM outbox o JOIN alert a ON a.alert_id = o.alert_id WHERE a.customer_id = ?",
                cliente);
        OutboxStore.Pending ultimaTentativa =
                new OutboxStore.Pending(id, "FRAUD_ALERTS", 7, "{}", cliente, Instant.now());

        doReturn(CompletableFuture.failedFuture(new IllegalStateException("broker indisponível")))
                .when(kafka).send(eq("fraud-alerts-dlq"), eq(cliente), any());
        store.fail(ultimaTentativa, new IllegalStateException("falha no envio"));
        assertThat(situacao(id)).isEqualTo("PENDING");
        assertThat(meters.get("fraud.outbox.pending").gauge().value()).isGreaterThanOrEqualTo(1);

        doReturn(CompletableFuture.completedFuture(null))
                .when(kafka).send(eq("fraud-alerts-dlq"), eq(cliente), any());
        store.fail(ultimaTentativa, new IllegalStateException("falha no envio"));
        assertThat(situacao(id)).isEqualTo("DEAD");
    }

    private String situacao(long id) {
        return jdbc.sql("SELECT status FROM outbox WHERE id = ?").param(id).query(String.class).single();
    }
}
