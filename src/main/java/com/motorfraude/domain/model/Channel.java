package com.motorfraude.domain.model;

/** Canal de origem da transação (mesmos valores do contrato transaction-event.schema.json). */
public enum Channel {
    CARD_PRESENT, ECOMMERCE, MOBILE, ATM, PIX
}
