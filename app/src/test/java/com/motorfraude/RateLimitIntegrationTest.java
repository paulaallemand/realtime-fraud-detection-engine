package com.motorfraude;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
        "fraude.rate-limit.ingestion.capacity=2",
        "fraude.rate-limit.ingestion.refill-per-second=1"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class RateLimitIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Test
    void terceiraChamadaSeguidaRecebe429ComRetryAfter() throws Exception {
        mvc.perform(post("/api/v1/transactions")
                        .header("X-Client-Id", "k6")
                        .header("X-API-Key", "dev-k6-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(evento()))
                .andExpect(status().isAccepted());
        for (int i = 0; i < 2; i++) {
            mvc.perform(post("/api/v1/transactions")
                            .header("X-Client-Id", "pix-gateway")
                            .header("X-API-Key", "dev-pix-key")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(evento()))
                    .andExpect(status().isAccepted());
        }
        mvc.perform(post("/api/v1/transactions")
                        .header("X-Client-Id", "pix-gateway")
                            .header("X-API-Key", "dev-pix-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(evento()))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));
    }

    private static String evento() {
        return """
                {"transactionId":"%s","customerId":"cli-rl","amount":"10.00","currency":"BRL",
                 "merchantId":"m-rl","merchantCategory":"5411","channel":"PIX",
                 "timestamp":"%s"}
                """.formatted(UUID.randomUUID(), Instant.now());
    }
}
