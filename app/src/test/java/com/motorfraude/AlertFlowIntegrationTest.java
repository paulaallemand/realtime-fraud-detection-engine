package com.motorfraude;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import com.motorfraude.domain.model.Severity;
import com.motorfraude.infrastructure.outbox.OutboxDispatcher;
import com.motorfraude.infrastructure.privacy.RetentionJob;

@ExtendWith(OutputCaptureExtension.class)
class AlertFlowIntegrationTest extends IntegrationTestBase {

    private static final String ENVIADOS = """
            SELECT count(*) FROM outbox o JOIN alert a ON a.alert_id = o.alert_id
            WHERE a.transaction_id = ? AND o.status = 'SENT'
            """;

    @Autowired
    OutboxDispatcher dispatcher;

    @Autowired
    RetentionJob retention;

    @Test
    void transacaoCriticaReentregueViraUmAlertaNosTresCanais() throws Exception {
        CompletableFuture<Boolean> threadVirtual = new CompletableFuture<>();
        ConcurrentHashMap<Severity, AtomicInteger> contados = new ConcurrentHashMap<>();
        doAnswer(invocation -> {
            threadVirtual.complete(Thread.currentThread().isVirtual());
            contados.computeIfAbsent(invocation.getArgument(0), s -> new AtomicInteger()).incrementAndGet();
            return invocation.callRealMethod();
        }).when(metrics).alertCreated(any());
        String cliente = "cli-fluxo-" + UUID.randomUUID();
        UUID id = UUID.randomUUID();
        String critica = evento(id, cliente, "100.00", "BRL", "merchant-bloqueado-1");
        UUID seguinte = UUID.randomUUID();

        publica("transactions", cliente, critica);
        publica("transactions", cliente, critica);
        publica("transactions", cliente, evento(seguinte, cliente, "15000.00", "BRL", "m-fluxo"));

        await(() -> alertasDaTransacao(seguinte) == 1 && conta(ENVIADOS, id) == 3);
        assertThat(alertasDaTransacao(id)).isEqualTo(1);
        Severity gravidade = Severity.valueOf(jdbc.sql("SELECT severity FROM alert WHERE transaction_id = ?")
                .param(id).query(String.class).single());
        assertThat(contados.get(gravidade)).hasValue(1);
        assertThat(threadVirtual.get(30, TimeUnit.SECONDS)).as("consumidor em thread virtual").isFalse();
    }

    @Test
    void pushForaDoArNaoAtrasaOsOutrosCanais() throws Exception {
        doThrow(new IllegalStateException("push indisponível")).when(push).send(startsWith("cli-falha-"), anyString());
        String cliente = "cli-falha-" + UUID.randomUUID();
        UUID id = UUID.randomUUID();

        publica("transactions", cliente, evento(id, cliente, "100.00", "BRL", "merchant-bloqueado-1"));

        String push = """
                SELECT count(*) FROM outbox o JOIN alert a ON a.alert_id = o.alert_id
                WHERE a.transaction_id = ? AND o.channel = 'PUSH' AND o.status = 'PENDING' AND o.attempts >= 1
                """;
        await(() -> conta(ENVIADOS, id) == 2 && conta(push, id) == 1);
    }

    @Test
    void cincoTransacoesEmDoisMinutosDisparamVelocidade() {
        String cliente = "cli-vel-" + UUID.randomUUID();

        for (int i = 0; i < 5; i++) {
            publica("transactions", cliente, evento(cliente, "10.00", "m-vel"));
        }

        await(() -> alertasDoCliente(cliente) == 1);
        assertThat(jdbc.sql("SELECT rule_hits::text FROM alert WHERE customer_id = ?")
                .param(cliente).query(String.class).single()).contains("velocidade-2min");
    }

    @Test
    void versaoNovaDeRegraValeSemReiniciar() {
        String regra = """
                {"id":"recarga-teste","version":%d,"name":"recarga","mode":"ACTIVE","weight":0.4,
                 "condition":{"type":"AMOUNT_ABOVE","amount":"%s","currency":"XTS"}}
                """;
        publica("rules", "recarga-teste", regra.formatted(1, "1000"));
        publica("rules", "recarga-teste", regra.formatted(2, "100"));

        await(() -> {
            UUID tentativa = UUID.randomUUID();
            publica("transactions", "cli-regra", evento(tentativa, "cli-regra-" + tentativa, "150.00", "XTS", "m-regra"));
            pausa(1000);
            return conta("""
                    SELECT count(*) FROM alert
                    WHERE transaction_id = ? AND rule_hits @> '[{"ruleId":"recarga-teste","ruleVersion":2}]'::jsonb
                    """, tentativa) == 1;
        });
    }

    @Test
    void duasInstanciasConcorrentesPublicamCadaAlertaUmaVez() throws Exception {
        String prefixo = "cli-par-" + UUID.randomUUID();
        ConcurrentHashMap<String, AtomicInteger> envios = new ConcurrentHashMap<>();
        doAnswer(invocation -> {
            String chave = invocation.getArgument(1);
            if (chave.startsWith(prefixo)) {
                envios.computeIfAbsent(chave, c -> new AtomicInteger()).incrementAndGet();
            }
            return CompletableFuture.supplyAsync(() -> null,
                    CompletableFuture.delayedExecutor(100, TimeUnit.MILLISECONDS));
        }).when(kafka).send(eq("fraud-alerts"), any(), any());

        int total = 60;
        for (int i = 0; i < total; i++) {
            alerts.saveWithOutbox(Alertas.leve(prefixo + "-" + i));
        }

        String enviados = """
                SELECT count(*) FROM outbox o JOIN alert a ON a.alert_id = o.alert_id
                WHERE a.customer_id LIKE ? AND o.status = 'SENT'
                """;
        try (ExecutorService instancias = Executors.newFixedThreadPool(2)) {
            long limite = System.currentTimeMillis() + 30_000;
            while (conta(enviados, prefixo + "%") < total && System.currentTimeMillis() < limite) {
                instancias.invokeAll(List.of(dispatcher::dispatchBatch, dispatcher::dispatchBatch));
            }
        }

        assertThat(conta(enviados, prefixo + "%")).isEqualTo(total);
        assertThat(envios).hasSize(total);
        assertThat(envios.values()).allSatisfy(vezes -> assertThat(vezes).hasValue(1));
    }

    @Test
    void retencaoApagaSoOQuePassouDoPrazo() {
        UUID antigo = alertaGravado(Instant.now().minus(2000, ChronoUnit.DAYS), "SENT");
        UUID recente = alertaGravado(Instant.now(), "SENT");
        UUID pendente = alertaGravado(Instant.now().minus(2000, ChronoUnit.DAYS), "PENDING");

        retention.purge();

        String existe = "SELECT count(*) FROM alert WHERE alert_id = ?";
        assertThat(List.of(conta(existe, antigo), conta(existe, recente), conta(existe, pendente)))
                .containsExactly(0L, 1L, 1L);
    }

    @Test
    void logSaiMascarado(CapturedOutput saida) {
        LoggerFactory.getLogger("teste").warn("falha para {}", "529.982.247-25",
                new IllegalStateException("cartão 4111111111111111 recusado"));

        assertThat(saida.getOut())
                .contains("falha para [cpf]", "cartão [cartão] recusado")
                .doesNotContain("529.982.247-25", "4111111111111111");
    }

    private UUID alertaGravado(Instant quando, String situacao) {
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
}
