package com.motorfraude;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import com.motorfraude.infrastructure.metrics.FraudMetrics;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class VirtualThreadIntegrationTest {

    @Autowired
    KafkaTemplate<String, String> kafka;

    @MockitoSpyBean
    FraudMetrics metrics;

    @Test
    void consumidorDoKafkaRodaEmThreadDePlataformaParaNaoPrenderAsDaApi() throws Exception {
        CompletableFuture<Boolean> virtual = new CompletableFuture<>();
        doAnswer(invocation -> {
            virtual.complete(Thread.currentThread().isVirtual());
            return invocation.callRealMethod();
        }).when(metrics).alertCreated(any());

        String cliente = "cli-thread-" + UUID.randomUUID();
        kafka.send("transactions", cliente, """
                {"transactionId":"%s","customerId":"%s","amount":"15000.00","currency":"BRL",
                 "merchantId":"m-thread","merchantCategory":"5411","channel":"PIX","timestamp":"%s"}
                """.formatted(UUID.randomUUID(), cliente, Instant.now())).get();

        assertThat(virtual.get(30, TimeUnit.SECONDS)).isFalse();
    }
}
