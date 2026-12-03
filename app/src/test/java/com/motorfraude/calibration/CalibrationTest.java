package com.motorfraude.calibration;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import com.motorfraude.domain.model.CustomerState;
import com.motorfraude.domain.model.RuleHit;
import com.motorfraude.domain.model.Transaction;
import com.motorfraude.domain.rule.EvaluationContext;
import com.motorfraude.domain.rule.RuleDefinition;
import com.motorfraude.domain.rule.RuleEngine;
import com.motorfraude.domain.rule.RuleMode;
import com.motorfraude.domain.rule.RuleParser;

import tools.jackson.databind.ObjectMapper;

class CalibrationTest {

    private static final Pattern SEED_ROW = Pattern.compile(
            "\\('([a-z0-9-]+)', (\\d+), '([^']*)', '(\\w+)', ([0-9.]+),\\s*'(\\{.*?\\})', 'migracao'\\)", Pattern.DOTALL);
    private static final Duration WINDOW = Duration.ofHours(1);
    private static final String BLOCKLIST = "lista-bloqueio";

    private record Sample(Set<String> hits, boolean fraud, String episode) {
    }

    private record Metrics(double precision, double recall, double episodeRecall, double falsePositiveRate) {

        double f1() {
            return precision + episodeRecall == 0 ? 0 : 2 * precision * episodeRecall / (precision + episodeRecall);
        }

        @Override
        public String toString() {
            return String.format(Locale.ROOT, "precisao=%.3f recall=%.3f recallEpisodio=%.3f falsoPositivo=%.4f f1=%.3f",
                    precision, recall, episodeRecall, falsePositiveRate, f1());
        }
    }

    @Test
    void seedWeightsOnSyntheticTraffic() throws IOException {
        List<RuleDefinition> rules = seedRules();
        Map<String, Double> weights = new LinkedHashMap<>();
        rules.forEach(r -> weights.put(r.id(), r.weight()));
        List<Sample> tuning = replay(rules, 1L);
        List<Sample> holdout = replay(rules, 2L);

        System.out.println("transacoes avaliadas=" + holdout.size()
                + " fraudes=" + holdout.stream().filter(Sample::fraud).count());
        rules.forEach(r -> System.out.println("regra " + r.id() + " sozinha: "
                + measure(holdout, Map.of(r.id(), 1.0), 0.3)));
        for (double threshold : new double[] {0.3, 0.5, 0.7, 0.9}) {
            System.out.println("atual limiar " + threshold + ": " + measure(holdout, weights, threshold));
        }
        for (double threshold : new double[] {0.3, 0.5}) {
            Map<String, Double> best = search(tuning, weights, threshold);
            System.out.println("busca limiar " + threshold + ": pesos " + best);
            System.out.println("  ajuste: " + measure(tuning, best, threshold));
            System.out.println("  validacao: " + measure(holdout, best, threshold));
        }

        Metrics alert = measure(holdout, weights, 0.3);
        assertThat(rules).hasSize(5);
        assertThat(alert.episodeRecall()).isGreaterThan(0.5);
        assertThat(alert.falsePositiveRate()).isLessThan(0.03);
    }

    private static Map<String, Double> search(List<Sample> samples, Map<String, Double> current, double threshold) {
        List<String> tunable = current.keySet().stream().filter(id -> !id.equals(BLOCKLIST)).toList();
        Map<String, Double> best = new LinkedHashMap<>(current);
        double bestScore = measure(samples, current, threshold).f1();
        double bestDistance = 0;
        int combinations = (int) Math.pow(9, tunable.size());
        for (int n = 0; n < combinations; n++) {
            Map<String, Double> candidate = new LinkedHashMap<>(current);
            int rest = n;
            double distance = 0;
            for (String id : tunable) {
                double weight = (rest % 9 + 1) / 10.0;
                rest /= 9;
                candidate.put(id, weight);
                distance += Math.abs(weight - current.get(id));
            }
            double score = measure(samples, candidate, threshold).f1();
            if (score > bestScore + 1e-9 || (score > bestScore - 1e-9 && distance < bestDistance)) {
                best = candidate;
                bestScore = score;
                bestDistance = distance;
            }
        }
        return best;
    }

    private static Metrics measure(List<Sample> samples, Map<String, Double> weights, double threshold) {
        long truePositive = 0;
        long falsePositive = 0;
        long fraud = 0;
        long legit = 0;
        Set<String> episodes = new HashSet<>();
        Set<String> caught = new HashSet<>();
        for (Sample sample : samples) {
            double score = 0;
            for (String id : sample.hits()) {
                score += weights.getOrDefault(id, 0.0);
            }
            boolean alerted = Math.round(Math.min(1.0, score) * 1000) / 1000.0 >= threshold;
            if (sample.fraud()) {
                fraud++;
                episodes.add(sample.episode());
                if (alerted) {
                    truePositive++;
                    caught.add(sample.episode());
                }
            } else {
                legit++;
                if (alerted) {
                    falsePositive++;
                }
            }
        }
        long alerts = truePositive + falsePositive;
        return new Metrics(alerts == 0 ? 0 : (double) truePositive / alerts, (double) truePositive / fraud,
                (double) caught.size() / episodes.size(), (double) falsePositive / legit);
    }

    private static List<Sample> replay(List<RuleDefinition> rules, long seed) {
        RuleEngine engine = new RuleEngine();
        Map<String, History> histories = new HashMap<>();
        List<Sample> samples = new ArrayList<>();
        for (SyntheticTraffic.Event event : SyntheticTraffic.generate(seed)) {
            Transaction tx = event.tx();
            CustomerState state = histories.computeIfAbsent(tx.customerId(), id -> new History()).record(tx);
            if (event.scored()) {
                Set<String> hits = new HashSet<>(engine.evaluate(rules, EvaluationContext.withState(tx, state))
                        .hits().stream().map(RuleHit::ruleId).toList());
                samples.add(new Sample(hits, event.fraud(), event.episode()));
            }
        }
        return samples;
    }

    private static final class History {

        private final List<Instant> window = new ArrayList<>();
        private final Set<String> devices = new HashSet<>();
        private long count;
        private BigDecimal sum = BigDecimal.ZERO;

        CustomerState record(Transaction tx) {
            long previousCount = count;
            BigDecimal previousSum = sum;
            boolean known = tx.device().map(devices::contains).orElse(false);
            window.add(tx.timestamp());
            window.removeIf(t -> t.isBefore(tx.timestamp().minus(WINDOW)));
            count++;
            sum = sum.add(tx.amount().amount());
            tx.device().ifPresent(devices::add);
            return new CustomerState(List.copyOf(window), previousCount, previousSum, known);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<RuleDefinition> seedRules() throws IOException {
        String sql = new ClassPathResource("db/migration/V3__regras_iniciais.sql")
                .getContentAsString(StandardCharsets.UTF_8);
        RuleParser parser = new RuleParser(WINDOW);
        ObjectMapper json = new ObjectMapper();
        List<RuleDefinition> rules = new ArrayList<>();
        Matcher row = SEED_ROW.matcher(sql);
        while (row.find()) {
            rules.add(new RuleDefinition(row.group(1), Integer.parseInt(row.group(2)), row.group(3),
                    RuleMode.valueOf(row.group(4)), Double.parseDouble(row.group(5)),
                    parser.parse(json.readValue(row.group(6), Map.class))));
        }
        return rules;
    }
}
