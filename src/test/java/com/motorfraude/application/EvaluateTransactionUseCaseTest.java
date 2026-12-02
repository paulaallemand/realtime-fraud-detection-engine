package com.motorfraude.application;

import static com.motorfraude.domain.Fixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import com.motorfraude.application.EvaluateTransactionUseCase.Status;
import com.motorfraude.domain.model.Alert;
import com.motorfraude.domain.model.Channel;
import com.motorfraude.domain.model.CustomerState;
import com.motorfraude.domain.model.Money;
import com.motorfraude.domain.model.Transaction;
import com.motorfraude.domain.port.AlertRepository;
import com.motorfraude.domain.port.CustomerStateStore;
import com.motorfraude.domain.port.DeduplicationStore;
import com.motorfraude.domain.rule.AmountAbove;
import com.motorfraude.domain.rule.RuleDefinition;
import com.motorfraude.domain.rule.RuleEngine;
import com.motorfraude.domain.rule.RuleMode;
import com.motorfraude.domain.rule.RuleRegistry;
import com.motorfraude.domain.rule.Velocity;

/**
 * Testa o caso de uso com implementações em memória das portas. Sem Kafka, Redis ou Postgres:
 * é a Arquitetura Limpa pagando o investimento.
 */
class EvaluateTransactionUseCaseTest {

    /** Redis em memória, com chave liga/desliga para simular queda. */
    static class FakeRedis implements DeduplicationStore, CustomerStateStore {
        final Set<UUID> processed = new HashSet<>();
        final Map<String, Map<UUID, Transaction>> windows = new LinkedHashMap<>();
        boolean down;

        @Override
        public boolean isProcessed(UUID id) {
            check();
            return processed.contains(id);
        }

        @Override
        public void markProcessed(UUID id) {
            check();
            processed.add(id);
        }

        @Override
        public CustomerState recordAndLoad(Transaction tx) {
            check();
            Map<UUID, Transaction> w = windows.computeIfAbsent(tx.customerId(), k -> new LinkedHashMap<>());
            w.put(tx.transactionId(), tx); // mesmo ID não conta duas vezes
            return new CustomerState(w.values().stream().map(Transaction::timestamp).toList(), 0, BigDecimal.ZERO, false);
        }

        void forgetDedup() {
            processed.clear(); // simula TTL expirado
        }

        private void check() {
            if (down) throw new IllegalStateException("redis fora");
        }
    }

    /** Postgres em memória com o mesmo contrato do UNIQUE(transaction_id). */
    static class FakeAlerts implements AlertRepository {
        final Map<UUID, Alert> byTransaction = new LinkedHashMap<>();
        boolean down;

        @Override
        public boolean saveWithOutbox(Alert alert) {
            if (down) throw new IllegalStateException("postgres fora");
            return byTransaction.putIfAbsent(alert.transactionId(), alert) == null;
        }
    }

    private FakeRedis redis;
    private FakeAlerts alerts;
    private EvaluateTransactionUseCase useCase;

    @BeforeEach
    void setUp() {
        redis = new FakeRedis();
        alerts = new FakeAlerts();
        RuleRegistry registry = new RuleRegistry();
        registry.apply(new RuleDefinition("valor-alto", 1, "valor alto", RuleMode.ACTIVE, 0.4,
                new AmountAbove(Money.of("10000", "BRL"))));
        registry.apply(new RuleDefinition("velocidade", 1, "velocidade", RuleMode.ACTIVE, 0.5,
                new Velocity(3, Duration.ofMinutes(2))));
        useCase = new EvaluateTransactionUseCase(registry, new RuleEngine(), redis, redis, alerts,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static Transaction tx(String customer, String amount, long secondsAgo) {
        return new Transaction(UUID.randomUUID(), customer, Money.of(amount, "BRL"), "m-1", "5411",
                Channel.PIX, null, null, NOW.minusSeconds(secondsAgo));
    }

    @Test
    void transacaoNormalNaoGeraAlerta() {
        assertThat(useCase.handle(tx("c", "50", 0)).status()).isEqualTo(Status.CLEAN);
        assertThat(alerts.byTransaction).isEmpty();
    }

    @Test
    void valorAltoGeraAlertaLow() {
        var out = useCase.handle(tx("c", "15000", 0));
        assertThat(out.status()).isEqualTo(Status.ALERT_CREATED);
        assertThat(out.alert().orElseThrow().partial()).isFalse();
    }

    @Test
    void mesmoEventoDuasVezesUmAlertaSo() {
        Transaction t = tx("c", "15000", 0);
        assertThat(useCase.handle(t).status()).isEqualTo(Status.ALERT_CREATED);
        assertThat(useCase.handle(t).status()).isEqualTo(Status.DUPLICATE);
        assertThat(alerts.byTransaction).hasSize(1);
    }

    @Test
    void dedupDoRedisExpiradaPostgresSegura() {
        Transaction t = tx("c", "15000", 0);
        useCase.handle(t);
        redis.forgetDedup();
        assertThat(useCase.handle(t).status()).isEqualTo(Status.ALERT_ALREADY_EXISTED);
        assertThat(alerts.byTransaction).hasSize(1);
    }

    @Test
    void velocidadeComEstadoDoRedis() {
        useCase.handle(tx("c", "10", 60));
        useCase.handle(tx("c", "10", 30));
        var terceira = useCase.handle(tx("c", "10", 0));
        assertThat(terceira.status()).isEqualTo(Status.ALERT_CREATED);
        assertThat(terceira.alert().orElseThrow().ruleIds()).containsExactly("velocidade");
    }

    @Test
    void redisForaDegradaEMarcaAlertaParcial() {
        redis.down = true;
        var out = useCase.handle(tx("c", "15000", 0));
        assertThat(out.status()).isEqualTo(Status.ALERT_CREATED);
        assertThat(out.alert().orElseThrow().partial()).isTrue();
        assertThat(out.evaluation().skipped()).containsExactly("velocidade");
    }

    @Test
    void postgresForaPropagaParaOKafkaReentregar() {
        alerts.down = true;
        Transaction t = tx("c", "15000", 0);
        assertThatThrownBy(() -> useCase.handle(t)).isInstanceOf(IllegalStateException.class);
        // não marcou como processada: a reentrega será avaliada de novo
        assertThat(redis.processed).doesNotContain(t.transactionId());

        alerts.down = false;
        assertThat(useCase.handle(t).status()).isEqualTo(Status.ALERT_CREATED);
    }

    /**
     * Teste de propriedade: para qualquer sequência de eventos com repetições (e com a dedup do
     * Redis perdida no meio do caminho), o número de alertas é igual ao de transações únicas
     * suspeitas. Gera um cenário aleatório a cada repetição.
     */
    @RepeatedTest(200)
    void reprocessamentoNuncaDuplicaAlerta() {
        Random random = new Random();
        List<Transaction> unicas = new ArrayList<>();
        for (int i = 0; i < 1 + random.nextInt(20); i++) {
            String valor = random.nextBoolean() ? "20000" : "10";
            unicas.add(tx("c-" + i, valor, 0)); // um cliente por transação: só a regra de valor importa
        }
        long suspeitas = unicas.stream().filter(t -> t.amount().amount().compareTo(new BigDecimal("10000")) > 0).count();

        List<Transaction> entregas = new ArrayList<>();
        for (Transaction t : unicas) {
            for (int k = 0; k < 1 + random.nextInt(4); k++) entregas.add(t); // reentregas
        }
        java.util.Collections.shuffle(entregas, random);

        for (Transaction t : entregas) {
            if (random.nextInt(10) == 0) redis.forgetDedup();
            useCase.handle(t);
        }
        assertThat(alerts.byTransaction).hasSize((int) suspeitas);
    }
}
