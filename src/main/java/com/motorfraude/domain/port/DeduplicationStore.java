package com.motorfraude.domain.port;

import java.util.UUID;

/**
 * Deduplicação rápida de eventos (segunda camada de idempotência, no Redis).
 *
 * <p>Separada em "consultar" e "marcar" de propósito: a marca só é gravada DEPOIS que o alerta
 * foi persistido. Se marcássemos antes (SET NX no início) e o processamento falhasse, a reentrega
 * do Kafka seria descartada como duplicata e o alerta se perderia.
 */
public interface DeduplicationStore {

    boolean isProcessed(UUID transactionId);

    void markProcessed(UUID transactionId);
}
