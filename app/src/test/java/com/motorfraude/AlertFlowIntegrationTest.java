package com.motorfraude;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.motorfraude.infrastructure.outbox.OutboxDispatcher;

class AlertFlowIntegrationTest extends IntegrationTestBase {

    private static final String ENVIADOS = """
            SELECT count(*) FROM outbox o JOIN alert a ON a.alert_id = o.alert_id
            WHERE a.transaction_id = ? AND o.status = 'SENT'
            """;

    @Autowired
    OutboxDispatcher dispatcher;

    @Test
    void transacaoCriticaReentregueViraUmAlertaNosTresCanais() {
        String cliente = "cli-fluxo-" + UUID.randomUUID();
        UUID id = UUID.randomUUID();
        String critica = evento(id, cliente, "100.00", "BRL", "merchant-bloqueado-1");
        UUID seguinte = UUID.randomUUID();

        publica("transactions", cliente, critica);
        publica("transactions", cliente, critica);
        publica("transactions", cliente, evento(seguinte, cliente, "15000.00", "BRL", "m-fluxo"));

        await(() -> alertasDaTransacao(seguinte) == 1 && conta(ENVIADOS, id) == 3);
        assertThat(alertasDaTransacao(id)).isEqualTo(1);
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
}
