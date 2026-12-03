package com.motorfraude;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.motorfraude.domain.model.Channel;
import com.motorfraude.domain.model.CustomerState;
import com.motorfraude.domain.model.Money;
import com.motorfraude.domain.model.Transaction;
import com.motorfraude.domain.port.CustomerStateStore;

class CustomerStateIntegrationTest extends IntegrationTestBase {

    @Autowired
    CustomerStateStore estado;

    @Test
    void reentregaDentroDaJanelaNaoContaDuasVezesNoRedis() {
        String cliente = "cli-estado-" + UUID.randomUUID();
        Instant agora = Instant.now();
        Transaction primeira = compra(cliente, "100.00", agora);

        estado.recordAndLoad(primeira);
        CustomerState reentrega = estado.recordAndLoad(primeira);
        CustomerState seguinte = estado.recordAndLoad(compra(cliente, "50.00", agora.plusSeconds(1)));

        assertThat(reentrega.recentTimestamps()).hasSize(1);
        assertThat(seguinte.recentTimestamps()).hasSize(2);
        assertThat(seguinte.historyCount()).isEqualTo(1);
        assertThat(seguinte.historySum()).isEqualByComparingTo(new BigDecimal("100"));
        assertThat(seguinte.deviceKnown()).isTrue();
    }

    private static Transaction compra(String cliente, String valor, Instant quando) {
        return new Transaction(UUID.randomUUID(), cliente, Money.of(valor, "BRL"), "m-estado", "5411",
                Channel.PIX, "aparelho-1", null, quando);
    }
}
