package com.motorfraude;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Kafka fora do ar: o producer falha ao enviar. A API deve responder 503 com Retry-After,
 * em vez de aceitar um evento que não foi gravado no log.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class KafkaDownIntegrationTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    KafkaTemplate<String, String> kafka;

    @Test
    void kafkaForaDoArRetorna503() throws Exception {
        given(kafka.send(anyString(), anyString(), anyString()))
                .willReturn(CompletableFuture.failedFuture(new IllegalStateException("broker indisponível")));

        mvc.perform(post("/api/v1/transactions")
                        .header("X-Client-Id", "kafka-down")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"transactionId":"%s","customerId":"cli-503","amount":"10.00","currency":"BRL",
                                 "merchantId":"m-503","merchantCategory":"5411","channel":"PIX",
                                 "timestamp":"%s"}
                                """.formatted(UUID.randomUUID(), Instant.now())))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().exists("Retry-After"));
    }
}
