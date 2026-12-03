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

/**
 * Tratamento de erro dos consumidores.
 * <ul>
 *   <li>Dado inválido (JSON quebrado, regra malformada): vai para a DLQ, não é retentado.</li>
 *   <li>Falha transitória (Postgres fora): retenta com backoff exponencial e jitter, sem limite.
 *       O offset não avança, então o evento espera no Kafka e nada se perde.</li>
 * </ul>
 */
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
                // Espera a confirmação da DLQ antes de liberar o offset: se o envio falhar,
                // a exceção sobe e o evento é reprocessado, em vez de sumir.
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
