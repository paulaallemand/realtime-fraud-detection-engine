package com.motorfraude.infrastructure.config;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import com.motorfraude.application.EvaluateTransactionUseCase;
import com.motorfraude.domain.port.AlertRepository;
import com.motorfraude.domain.port.CustomerStateStore;
import com.motorfraude.domain.port.DeduplicationStore;
import com.motorfraude.domain.rule.RuleEngine;
import com.motorfraude.domain.rule.RuleParser;
import com.motorfraude.domain.rule.RuleRegistry;

@Configuration
@EnableScheduling
@EnableConfigurationProperties(FraudeProperties.class)
public class MotorConfiguration {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    RuleParser ruleParser(FraudeProperties props) {
        return new RuleParser(props.stateMaxWindow());
    }

    @Bean
    RuleRegistry ruleRegistry() {
        return new RuleRegistry();
    }

    @Bean
    RuleEngine ruleEngine() {
        return new RuleEngine();
    }

    @Bean
    EvaluateTransactionUseCase evaluateTransactionUseCase(RuleRegistry rules, RuleEngine engine,
                                                          CustomerStateStore state, DeduplicationStore dedup,
                                                          AlertRepository alerts, Clock clock) {
        return new EvaluateTransactionUseCase(rules, engine, state, dedup, alerts, clock);
    }
}
