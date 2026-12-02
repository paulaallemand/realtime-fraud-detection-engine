package com.motorfraude.domain.rule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.motorfraude.domain.model.Channel;
import com.motorfraude.domain.model.Money;

class RuleParserTest {

    private final RuleParser parser = new RuleParser(Duration.ofHours(1));

    @Test
    void leTodosOsTiposSimples() {
        assertThat(parser.parse(Map.of("type", "AMOUNT_ABOVE", "amount", "10000.00", "currency", "BRL")))
                .isEqualTo(new AmountAbove(Money.of("10000", "BRL")));
        assertThat(parser.parse(Map.of("type", "VELOCITY", "minCount", 5, "window", "PT2M")))
                .isEqualTo(new Velocity(5, Duration.ofMinutes(2)));
        assertThat(parser.parse(Map.of("type", "PROFILE_DEVIATION", "multiplier", "5", "minHistory", 5)))
                .isEqualTo(new ProfileDeviation(new BigDecimal("5"), 5));
        assertThat(parser.parse(Map.of("type", "BLOCKLIST", "field", "DEVICE", "values", List.of("d1"))))
                .isEqualTo(new Blocklist(Blocklist.Field.DEVICE, Set.of("d1")));
        assertThat(parser.parse(Map.of("type", "CHANNEL_IN", "channels", List.of("PIX"))))
                .isEqualTo(new ChannelIn(Set.of(Channel.PIX)));
        assertThat(parser.parse(Map.of("type", "KNOWN_DEVICE"))).isEqualTo(new KnownDevice());
    }

    @Test
    void leArvoreComposta() {
        Map<String, Object> json = Map.of("type", "ALL_OF", "rules", List.of(
                Map.of("type", "AMOUNT_ABOVE", "amount", "3000", "currency", "BRL"),
                Map.of("type", "NOT", "rule", Map.of("type", "KNOWN_DEVICE"))));
        assertThat(parser.parse(json)).isEqualTo(new AllOf(List.of(
                new AmountAbove(Money.of("3000", "BRL")), new Not(new KnownDevice()))));
    }

    @Test
    void recusaTipoDesconhecido() {
        assertThatThrownBy(() -> parser.parse(Map.of("type", "SCRIPT", "code", "rm -rf /")))
                .isInstanceOf(InvalidRuleException.class).hasMessageContaining("desconhecido");
    }

    @Test
    void recusaParametroInvalido() {
        assertThatThrownBy(() -> parser.parse(Map.of("type", "VELOCITY", "minCount", 5, "window", "2 minutos")))
                .isInstanceOf(InvalidRuleException.class);
        assertThatThrownBy(() -> parser.parse(Map.of("type", "AMOUNT_ABOVE", "amount", "-1", "currency", "BRL")))
                .isInstanceOf(InvalidRuleException.class);
        assertThatThrownBy(() -> parser.parse(Map.of("type", "ALL_OF", "rules", List.of())))
                .isInstanceOf(InvalidRuleException.class);
    }

    @Test
    void recusaJanelaMaiorQueOQueORedisGuarda() {
        assertThatThrownBy(() -> parser.parse(Map.of("type", "VELOCITY", "minCount", 5, "window", "PT2H")))
                .isInstanceOf(InvalidRuleException.class).hasMessageContaining("máximo");
    }

    @Test
    void recusaArvoreProfundaDemais() {
        Map<String, Object> node = Map.of("type", "KNOWN_DEVICE");
        for (int i = 0; i < RuleParser.MAX_DEPTH; i++) {
            node = Map.of("type", "NOT", "rule", node);
        }
        Map<String, Object> fundo = node;
        assertThatThrownBy(() -> parser.parse(fundo)).isInstanceOf(InvalidRuleException.class);
    }
}
