package com.motorfraude;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.motorfraude.domain.model.Alert;
import com.motorfraude.domain.model.RuleHit;
import com.motorfraude.domain.model.Severity;

final class Alertas {

    private Alertas() {
    }

    static Alert leve(String cliente) {
        return new Alert(UUID.randomUUID(), UUID.randomUUID(), cliente, List.of(new RuleHit("valor-alto", 1, 0.4)),
                0.4, Severity.LOW, false, Instant.now(), Instant.now());
    }
}
