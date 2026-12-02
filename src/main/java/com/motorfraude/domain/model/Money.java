package com.motorfraude.domain.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Value object de dinheiro: valor + moeda, imutável e sem identidade.
 *
 * <p>Usa {@link BigDecimal} porque ponto flutuante binário (double) não representa 0,10
 * exatamente; em dinheiro, erro de centavo é bug contábil. A escala é normalizada em 4 casas
 * (o contrato aceita até 4) para que {@code equals} não dependa de "10" versus "10.00".
 */
public record Money(BigDecimal amount, String currency) implements Comparable<Money> {

    private static final Pattern CURRENCY = Pattern.compile("^[A-Z]{3}$");
    public static final int SCALE = 4;

    public Money {
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(currency, "currency");
        if (amount.signum() < 0) {
            throw new IllegalArgumentException("valor não pode ser negativo: " + amount);
        }
        if (!CURRENCY.matcher(currency).matches()) {
            throw new IllegalArgumentException("moeda deve ser ISO 4217 (3 letras maiúsculas): " + currency);
        }
        amount = amount.setScale(SCALE, RoundingMode.HALF_EVEN);
    }

    public static Money of(String amount, String currency) {
        return new Money(new BigDecimal(amount), currency);
    }

    public boolean isGreaterThan(Money other) {
        return compareTo(other) > 0;
    }

    /** Compara só valores da mesma moeda: comparar real com dólar é erro de programação. */
    @Override
    public int compareTo(Money other) {
        if (!currency.equals(other.currency)) {
            throw new IllegalArgumentException("moedas diferentes: " + currency + " e " + other.currency);
        }
        return amount.compareTo(other.amount);
    }

    @Override
    public String toString() {
        return currency + " " + amount.toPlainString();
    }
}
