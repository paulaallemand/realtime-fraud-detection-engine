package com.motorfraude.domain.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class AlertTest {

    private final UUID tx = UUID.fromString("0b6f1d0e-6a39-4d2b-9c3e-1f1f1f1f1f1f");

    @Test
    void mesmoEventoEMesmasRegrasGeramMesmoId() {
        UUID a = Alert.deterministicId(tx, List.of(new RuleHit("valor-alto", 1, 0.4), new RuleHit("velocidade-2min", 1, 0.5)));
        UUID b = Alert.deterministicId(tx, List.of(new RuleHit("velocidade-2min", 1, 0.5), new RuleHit("valor-alto", 1, 0.4)));
        assertThat(a).isEqualTo(b); // a ordem das regras não importa
    }

    @Test
    void outraVersaoDaRegraGeraOutroId() {
        UUID v1 = Alert.deterministicId(tx, List.of(new RuleHit("valor-alto", 1, 0.4)));
        UUID v2 = Alert.deterministicId(tx, List.of(new RuleHit("valor-alto", 2, 0.4)));
        assertThat(v1).isNotEqualTo(v2);
    }

    @Test
    void ehUmUuidVersao5() {
        UUID id = Alert.deterministicId(tx, List.of(new RuleHit("valor-alto", 1, 0.4)));
        assertThat(id.version()).isEqualTo(5);
        assertThat(id.variant()).isEqualTo(2);
    }

    @Test
    void uuidV5ConfereComVetorConhecido() {
        // Vetor de teste do RFC 9562 (apêndice A.4): namespace DNS + "www.example.com"
        UUID dns = UUID.fromString("6ba7b810-9dad-11d1-80b4-00c04fd430c8");
        assertThat(Alert.uuidV5(dns, "www.example.com"))
                .isEqualTo(UUID.fromString("2ed6657d-e927-568b-95e1-2665a8aea6a2"));
    }
}
