package com.motorfraude.domain.port;

import com.motorfraude.domain.model.Alert;

/**
 * Persistência de alertas (terceira camada de idempotência, no Postgres).
 */
public interface AlertRepository {

    /**
     * Grava o alerta e as mensagens de saída (outbox) na mesma transação do banco.
     *
     * @return true se gravou; false se já existia alerta para a transação (duplicata ignorada).
     */
    boolean saveWithOutbox(Alert alert);
}
