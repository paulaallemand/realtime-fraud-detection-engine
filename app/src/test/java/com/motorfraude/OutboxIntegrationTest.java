package com.motorfraude;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;

import java.time.Instant;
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
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import com.motorfraude.domain.model.Alert;
import com.motorfraude.domain.model.RuleHit;
import com.motorfraude.domain.model.Severity;
import com.motorfraude.domain.port.AlertRepository;
import com.motorfraude.infrastructure.outbox.OutboxDispatcher;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@SuppressWarnings("unchecked")
class OutboxIntegrationTest {

    @Autowired
    AlertRepository alerts;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    OutboxDispatcher dispatcher;

    @MockitoSpyBean(name = "kafkaTemplate")
    @SuppressWarnings("rawtypes")
    KafkaTemplate kafka;

    @Test
    void duasInstanciasConcorrentesPublicamCadaAlertaUmaVez() throws Exception {
        String prefixo = "cli-par-" + UUID.randomUUID();
        ConcurrentHashMap<String, AtomicInteger> envios = new ConcurrentHashMap<>();
        doAnswer(invocation -> {
            envios.computeIfAbsent(String.valueOf(invocation.<Object>getArgument(1)), key -> new AtomicInteger()).incrementAndGet();
            return CompletableFuture.supplyAsync(() -> null,
                    CompletableFuture.delayedExecutor(100, TimeUnit.MILLISECONDS));
        }).when(kafka).send(eq("fraud-alerts"), any(), any());

        int total = 60;
        for (int i = 0; i < total; i++) {
            alerts.saveWithOutbox(alerta(prefixo + "-" + i));
        }

        try (ExecutorService instancias = Executors.newFixedThreadPool(2)) {
            long limite = System.currentTimeMillis() + 30_000;
            while (enviados(prefixo) < total && System.currentTimeMillis() < limite) {
                instancias.invokeAll(List.of(this::ciclo, this::ciclo));
            }
        }

        assertThat(enviados(prefixo)).isEqualTo(total);
        assertThat(envios).hasSize(total);
        assertThat(envios.values()).allSatisfy(vezes -> assertThat(vezes.get()).isEqualTo(1));
    }

    private Void ciclo() throws InterruptedException {
        dispatcher.tick();
        return null;
    }

    private static Alert alerta(String cliente) {
        UUID transacao = UUID.randomUUID();
        return new Alert(UUID.randomUUID(), transacao, cliente, List.of(new RuleHit("valor-alto", 1, 0.4)), 0.4,
                Severity.LOW, false, Instant.now(), Instant.now());
    }

    private long enviados(String prefixo) {
        return jdbc.sql("""
                SELECT count(*) FROM outbox o JOIN alert a ON a.alert_id = o.alert_id
                WHERE a.customer_id LIKE ? AND o.status = 'SENT'
                """).param(prefixo + "%").query(Long.class).single();
    }
}
