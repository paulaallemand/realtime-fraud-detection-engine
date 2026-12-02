package com.motorfraude.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.motorfraude.domain.model.Channel;
import com.motorfraude.domain.model.CustomerState;
import com.motorfraude.domain.model.Money;
import com.motorfraude.domain.model.Transaction;

/** Construtores de dados de teste, para os testes lerem como especificação. */
public final class Fixtures {

    public static final Instant NOW = Instant.parse("2026-12-03T12:00:00Z");

    private Fixtures() {
    }

    public static Transaction tx(String amount) {
        return tx(amount, Channel.CARD_PRESENT, "device-1");
    }

    public static Transaction tx(String amount, Channel channel, String deviceId) {
        return new Transaction(UUID.randomUUID(), "cliente-1", Money.of(amount, "BRL"), "merchant-1", "5411",
                channel, deviceId, null, NOW);
    }

    public static Transaction withMerchant(Transaction t, String merchantId) {
        return new Transaction(t.transactionId(), t.customerId(), t.amount(), merchantId, t.merchantCategory(),
                t.channel(), t.deviceId(), t.location(), t.timestamp());
    }

    /** Estado com N transações recentes, espaçadas de {@code secondsApart} até NOW. */
    public static CustomerState stateWithRecent(int count, long secondsApart) {
        List<Instant> ts = java.util.stream.IntStream.range(0, count)
                .mapToObj(i -> NOW.minusSeconds(i * secondsApart))
                .toList();
        return new CustomerState(ts, 0, BigDecimal.ZERO, false);
    }

    public static CustomerState profile(long count, String sum, boolean deviceKnown) {
        return new CustomerState(List.of(NOW), count, new BigDecimal(sum), deviceKnown);
    }
}
