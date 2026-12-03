package com.motorfraude.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.motorfraude.infrastructure.config.FraudeProperties;
import com.motorfraude.infrastructure.web.ApiKeyFilter;

class ApiKeyFilterTest {

    private final ApiKeyFilter filtro = new ApiKeyFilter(new FraudeProperties(null, null, null, null, null,
            new FraudeProperties.Security(Map.of("pix-gateway", "chave-pix", "k6", "chave-k6", "desligado", "")),
            null, null));

    @Test
    void soAceitaChaveDoProprioCliente() throws Exception {
        assertThat(status("pix-gateway", "chave-pix")).isEqualTo(200);
        assertThat(status("pix-gateway", "errada")).isEqualTo(401);
        assertThat(status("pix-gateway", "chave-k6")).isEqualTo(401);
        assertThat(status("desconhecido", "chave-pix")).isEqualTo(401);
        assertThat(status("pix-gateway", null)).isEqualTo(401);
        assertThat(status("desligado", "")).isEqualTo(401);
    }

    private int status(String cliente, String chave) throws Exception {
        MockHttpServletRequest pedido = new MockHttpServletRequest("POST", "/api/v1/transactions");
        pedido.addHeader("X-Client-Id", cliente);
        if (chave != null) {
            pedido.addHeader("X-API-Key", chave);
        }
        MockHttpServletResponse resposta = new MockHttpServletResponse();
        filtro.doFilter(pedido, resposta, new MockFilterChain());
        return resposta.getStatus();
    }
}
