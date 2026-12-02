package com.motorfraude.domain.rule;

import static com.motorfraude.domain.Fixtures.profile;
import static com.motorfraude.domain.Fixtures.stateWithRecent;
import static com.motorfraude.domain.Fixtures.tx;
import static com.motorfraude.domain.Fixtures.withMerchant;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import com.motorfraude.domain.model.Channel;
import com.motorfraude.domain.model.Money;
import com.motorfraude.domain.model.Transaction;

class ConditionsTest {

    private static EvaluationContext semEstado(Transaction t) {
        return EvaluationContext.withoutState(t);
    }

    @Nested
    class ValorAcima {
        private final AmountAbove regra = new AmountAbove(Money.of("10000.00", "BRL"));

        @Test
        void disparaSoAcimaDoLimite() {
            assertThat(regra.test(semEstado(tx("10000.00")))).isFalse(); // igual não dispara
            assertThat(regra.test(semEstado(tx("10000.01")))).isTrue();
        }

        @Test
        void outraMoedaNaoDispara() {
            Transaction usd = new Transaction(java.util.UUID.randomUUID(), "c", Money.of("99999", "USD"), "m",
                    "5411", Channel.ECOMMERCE, null, null, com.motorfraude.domain.Fixtures.NOW);
            assertThat(regra.test(semEstado(usd))).isFalse();
        }
    }

    @Nested
    class Velocidade {
        private final Velocity regra = new Velocity(5, Duration.ofMinutes(2));

        @Test
        void cincoEmDoisMinutosDispara() {
            // 5 transações espaçadas de 29 s: a mais antiga está a 116 s, dentro da janela
            assertThat(regra.test(EvaluationContext.withState(tx("10"), stateWithRecent(5, 29)))).isTrue();
        }

        @Test
        void quatroNaoDispara() {
            assertThat(regra.test(EvaluationContext.withState(tx("10"), stateWithRecent(4, 10)))).isFalse();
        }

        @Test
        void transacaoForaDaJanelaNaoConta() {
            // espaçadas de 30 s: a 5ª está a exatamente 120 s, fora de (agora - 2 min, agora]
            assertThat(regra.test(EvaluationContext.withState(tx("10"), stateWithRecent(5, 30)))).isFalse();
        }

        @Test
        void precisaDeEstado() {
            assertThat(regra.requiresState()).isTrue();
        }
    }

    @Nested
    class DesvioDePerfil {
        private final ProfileDeviation regra = new ProfileDeviation(new BigDecimal("5"), 5);

        @Test
        void acimaDeCincoVezesAMediaDispara() {
            // média = 1000 / 10 = 100; limite = 500
            assertThat(regra.test(EvaluationContext.withState(tx("500.00"), profile(10, "1000", true)))).isFalse();
            assertThat(regra.test(EvaluationContext.withState(tx("500.01"), profile(10, "1000", true)))).isTrue();
        }

        @Test
        void historicoCurtoNaoDispara() {
            assertThat(regra.test(EvaluationContext.withState(tx("99999"), profile(4, "40", true)))).isFalse();
        }
    }

    @Nested
    class ListaDeBloqueio {
        @Test
        void comercianteBloqueado() {
            Blocklist regra = new Blocklist(Blocklist.Field.MERCHANT, Set.of("m-ruim"));
            assertThat(regra.test(semEstado(withMerchant(tx("1"), "m-ruim")))).isTrue();
            assertThat(regra.test(semEstado(tx("1")))).isFalse();
        }

        @Test
        void dispositivoBloqueadoESemDispositivo() {
            Blocklist regra = new Blocklist(Blocklist.Field.DEVICE, Set.of("d-ruim"));
            assertThat(regra.test(semEstado(tx("1", Channel.MOBILE, "d-ruim")))).isTrue();
            assertThat(regra.test(semEstado(tx("1", Channel.MOBILE, null)))).isFalse();
        }
    }

    @Nested
    class Compostas {
        private final Condition verdadeira = new ChannelIn(Set.of(Channel.CARD_PRESENT));
        private final Condition falsa = new ChannelIn(Set.of(Channel.PIX));
        private final EvaluationContext ctx = semEstado(tx("1"));

        @Test
        void allOf() {
            assertThat(new AllOf(List.of(verdadeira, verdadeira)).test(ctx)).isTrue();
            assertThat(new AllOf(List.of(verdadeira, falsa)).test(ctx)).isFalse();
        }

        @Test
        void anyOf() {
            assertThat(new AnyOf(List.of(falsa, verdadeira)).test(ctx)).isTrue();
            assertThat(new AnyOf(List.of(falsa, falsa)).test(ctx)).isFalse();
        }

        @Test
        void not() {
            assertThat(new Not(falsa).test(ctx)).isTrue();
            assertThat(new Not(verdadeira).test(ctx)).isFalse();
        }

        @Test
        void allOfParaNoPrimeiroFalso() {
            // Se avaliasse a segunda condição, lançaria exceção por falta de estado.
            AllOf regra = new AllOf(List.of(falsa, new Velocity(2, Duration.ofMinutes(1))));
            assertThat(regra.test(ctx)).isFalse();
        }

        @Test
        void compostaPrecisaDeEstadoSeAlgumFilhoPrecisa() {
            assertThat(new AllOf(List.of(verdadeira, new Not(new KnownDevice()))).requiresState()).isTrue();
            assertThat(new AnyOf(List.of(verdadeira, falsa)).requiresState()).isFalse();
        }

        @Test
        void ecommerceAltoEmDispositivoNovo() {
            Condition regra = new AllOf(List.of(
                    new AmountAbove(Money.of("3000", "BRL")),
                    new ChannelIn(Set.of(Channel.ECOMMERCE)),
                    new Not(new KnownDevice())));
            Transaction compra = tx("3500", Channel.ECOMMERCE, "device-novo");
            assertThat(regra.test(EvaluationContext.withState(compra, profile(10, "1000", false)))).isTrue();
            assertThat(regra.test(EvaluationContext.withState(compra, profile(10, "1000", true)))).isFalse();
        }
    }
}
