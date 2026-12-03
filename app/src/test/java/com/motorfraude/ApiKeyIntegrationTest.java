package com.motorfraude;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ApiKeyIntegrationTest {

    @Autowired
    MockMvc mvc;

    @ParameterizedTest
    @CsvSource({
            "pix-gateway,dev-pix-key,202",
            "pix-gateway,errada,401",
            "pix-gateway,dev-k6-key,401",
            "desconhecido,dev-pix-key,401",
            "pix-gateway,,401"
    })
    void soAceitaChaveDoProprioCliente(String cliente, String chave, int esperado) throws Exception {
        var request = post("/api/v1/transactions")
                .header("X-Client-Id", cliente)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"transactionId":"%s","customerId":"cli-auth","amount":"10.00","currency":"BRL",
                         "merchantId":"m-auth","merchantCategory":"5411","channel":"PIX","timestamp":"%s"}
                        """.formatted(UUID.randomUUID(), Instant.now()));
        if (chave != null) {
            request.header("X-API-Key", chave);
        }
        mvc.perform(request).andExpect(status().is(esperado));
    }
}
