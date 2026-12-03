package com.motorfraude.infrastructure.messaging;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.util.backoff.ExponentialBackOff;

import com.motorfraude.infrastructure.config.FraudeProperties;
import com.motorfraude.infrastructure.metrics.FraudMetrics;
import com.motorfraude.infrastructure.privacy.PersonalData;

import tools.jackson.core.JacksonException;

@Configuration
public class KafkaErrorHandlingConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaErrorHandlingConfig.class);

    @Bean
    CommonErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> kafka, FraudeProperties props,
                                         FraudMetrics metrics) {
        ConsumerRecordRecoverer recoverer = (record, ex) -> {
            log.error("mensagem desistida: topico={} offset={} motivo={}",
                    record.topic(), record.offset(), ex.getMessage());
            if (record.topic().equals(props.topics().transactions())) {
                try {
                    kafka.send(props.topics().transactionsDlq(), PersonalData.mask(String.valueOf(record.key())),
                            PersonalData.mask(String.valueOf(record.value()))).get(10, TimeUnit.SECONDS);
                    metrics.deadLettered(props.topics().transactionsDlq());
                } catch (Exception e) {
                    throw new IllegalStateException("falha ao enviar para a DLQ", e);
                }
            }
        };

        ExponentialBackOff limited = backOff(props);
        limited.setMaxAttempts(props.consumer().maxRetries());
        ExponentialBackOff untilRecovery = backOff(props);

        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, limited);
        handler.setBackOffFunction((record, ex) -> isOutage(ex) ? untilRecovery : null);
        handler.addNotRetryableExceptions(IllegalArgumentException.class, JacksonException.class);
        return handler;
    }

    private static ExponentialBackOff backOff(FraudeProperties props) {
        long initial = props.consumer().retryInitial().toMillis();
        ExponentialBackOff backOff = new ExponentialBackOff(initial, 2.0);
        backOff.setMaxInterval(props.consumer().retryMax().toMillis());
        backOff.setMaxElapsedTime(Long.MAX_VALUE);
        backOff.setJitter(initial);
        return backOff;
    }

    static boolean isOutage(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof DataAccessResourceFailureException
                    || cause instanceof TransientDataAccessException
                    || cause instanceof RecoverableDataAccessException
                    || cause instanceof CannotCreateTransactionException
                    || cause instanceof TransactionSystemException) {
                return true;
            }
        }
        return false;
    }
}
