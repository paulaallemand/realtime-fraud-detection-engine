package com.motorfraude.domain.rule;

/** Definição de regra inválida (tipo desconhecido, parâmetro faltando, valor fora do limite). */
public class InvalidRuleException extends RuntimeException {

    public InvalidRuleException(String message) {
        super(message);
    }

    public InvalidRuleException(String message, Throwable cause) {
        super(message, cause);
    }
}
