package com.motorfraude.privacy;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.motorfraude.infrastructure.privacy.PersonalData;

class PersonalDataTest {

    @Test
    void mascaraCpfCartaoEEmail() {
        String texto = "cpf 529.982.247-25 e 52998224725, cartão 4111 1111 1111 1111, contato ana.lima@exemplo.com";

        assertThat(PersonalData.mask(texto))
                .isEqualTo("cpf [cpf] e [cpf], cartão [cartão], contato ***@exemplo.com");
    }

    @Test
    void naoMascaraIdentificadoresTecnicos() {
        assertThat(List.of(
                "5f1c2d3e-8a4b-4c6d-9e0f-1a2b3c4d5e6f",
                "00000000-1234-4111-8111-111111111111",
                "offset=1796319000000",
                "pedido 12345678901",
                "cliente-52998224725"))
                .allSatisfy(texto -> assertThat(PersonalData.mask(texto)).isEqualTo(texto));
    }

    @Test
    void reconheceDocumentoOuCartaoUsadoComoIdentificador() {
        assertThat(PersonalData.isDocumentOrCard("529.982.247-25")).isTrue();
        assertThat(PersonalData.isDocumentOrCard("4111111111111111")).isTrue();
        assertThat(PersonalData.isDocumentOrCard("cliente-42")).isFalse();
    }
}
