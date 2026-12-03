package com.motorfraude;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

class ApiContractIntegrationTest extends IntegrationTestBase {

    @Autowired
    StringRedisTemplate redis;

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "aceita e gera alerta,   dev-pix-key, application/json, cli-api,        BRL,  202",
            "chave errada,           errada,      application/json, cli-api,        BRL,  401",
            "conteúdo que não é JSON,dev-pix-key, text/plain,       cli-api,        BRL,  415",
            "moeda inválida,         dev-pix-key, application/json, cli-api,        real, 400",
            "CPF como identificador, dev-pix-key, application/json, 529.982.247-25, BRL,  400"
    })
    void contratoDaIngestao(String caso, String chave, String tipo, String cliente, String moeda, int esperado)
            throws Exception {
        UUID id = UUID.randomUUID();

        String resposta = envia("pix-gateway", chave, tipo, evento(id, cliente, "20000.00", moeda, "m-api"))
                .andExpect(status().is(esperado))
                .andReturn().getResponse().getContentAsString();

        assertThat(resposta).doesNotContain("529.982");
        if (esperado == 202) {
            await(() -> alertasDaTransacao(id) == 1);
        } else {
            assertThat(alertasDaTransacao(id)).isZero();
        }
    }

    @Test
    void semFichasNoBaldeRecebe429ComRetryAfter() throws Exception {
        String balde = "ratelimit:ingestion:k6";
        redis.opsForHash().put(balde, "tokens", "0");
        redis.opsForHash().put(balde, "ts", String.valueOf(System.currentTimeMillis() + 60_000));
        try {
            envia("k6", "dev-k6-key", MediaType.APPLICATION_JSON_VALUE, evento("cli-429", "10.00", "m-api"))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(header().exists("Retry-After"));
        } finally {
            redis.delete(balde);
        }
    }

    @Test
    void kafkaForaDoArRetorna503() throws Exception {
        doReturn(CompletableFuture.failedFuture(new IllegalStateException("broker indisponível")))
                .when(kafka).send(eq("transactions"), eq("cli-503"), any());

        envia("pix-gateway", "dev-pix-key", MediaType.APPLICATION_JSON_VALUE, evento("cli-503", "10.00", "m-api"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().exists("Retry-After"));
    }

    private ResultActions envia(String cliente, String chave, String tipo, String corpo) throws Exception {
        return mvc.perform(post("/api/v1/transactions")
                .header("X-Client-Id", cliente)
                .header("X-API-Key", chave)
                .contentType(tipo)
                .content(corpo));
    }
}
