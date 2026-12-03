package com.motorfraude.infrastructure.messaging;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;

import com.motorfraude.infrastructure.config.FraudeProperties;

import tools.jackson.core.JacksonException;

@Configuration
public class KafkaErrorHandlingConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaErrorHandlingConfig.class);

    @Bean
    CommonErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> kafka, FraudeProperties props) {
        ExponentialBackOff backOff = new ExponentialBackOff(Duration.ofMillis(500).toMillis(), 2.0);
        backOff.setMaxInterval(Duration.ofSeconds(30).toMillis());
        backOff.setMaxElapsedTime(Long.MAX_VALUE);
        backOff.setJitter(Duration.ofMillis(500).toMillis());

        ConsumerRecordRecoverer recoverer = (record, ex) -> {
            log.error("mensagem enviada para DLQ: topico={} offset={} motivo={}",
                    record.topic(), record.offset(), ex.getMessage());
            if (record.topic().equals(props.topics().transactions())) {
                try {
                    kafka.send(props.topics().transactionsDlq(), String.valueOf(record.key()),
                            String.valueOf(record.value())).get(10, TimeUnit.SECONDS);
                } catch (Exception e) {
                    throw new IllegalStateException("falha ao enviar para a DLQ", e);
                }
            }
        };

        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, backOff);
        handler.addNotRetryableExceptions(IllegalArgumentException.class, JacksonException.class);
        return handler;
    }
}
