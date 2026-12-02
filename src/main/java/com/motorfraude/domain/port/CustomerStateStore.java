package com.motorfraude.domain.port;

import com.motorfraude.domain.model.CustomerState;
import com.motorfraude.domain.model.Transaction;

/**
 * Estado de curto prazo do cliente (janela de velocidade, perfil, dispositivos).
 * Implementado no Redis. Pode falhar: quem chama trata a falha e degrada.
 */
public interface CustomerStateStore {

    /**
     * Registra a transação no estado do cliente e devolve o estado resultante numa operação só.
     * Registrar de novo a mesma transação não pode contar duas vezes.
     */
    CustomerState recordAndLoad(Transaction transaction);
}
