package com.motorfraude.domain.rule;

/**
 * Modo de uma regra.
 * <ul>
 *   <li>ACTIVE: entra no score e pode gerar alerta.</li>
 *   <li>SHADOW: é avaliada e conta em métricas, mas não entra no score. Serve para medir quantos
 *       alertas uma regra nova geraria antes de ela incomodar cliente (mesma ideia de dark launch),
 *       e para "desligar" na hora uma regra com falso positivo em alta, sem deploy.</li>
 *   <li>DISABLED: não é avaliada.</li>
 * </ul>
 */
public enum RuleMode {
    ACTIVE, SHADOW, DISABLED
}
