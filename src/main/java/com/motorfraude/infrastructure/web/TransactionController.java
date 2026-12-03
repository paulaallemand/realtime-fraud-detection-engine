package com.motorfraude.infrastructure.web;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.motorfraude.infrastructure.config.FraudeProperties;
import com.motorfraude.infrastructure.messaging.TransactionEvent;
import com.motorfraude.infrastructure.redis.RedisRateLimiter;

import jakarta.validation.Valid;
import tools.jackson.databind.ObjectMapper;

/**
 * Entrada REST para sistemas que não publicam em Kafka.
 * Valida, aplica rate limit por produtor (X-Client-Id), publica no tópico transactions e responde
 * 202 Accepted: o veredito sai depois, no tópico fraud-alerts. Se o Kafka não responde, 503.
 */
@RestController
@RequestMapping("/api/v1/transactions")
public class TransactionController {

    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper json;
    private final RedisRateLimiter limiter;
    private final FraudeProperties props;

    public TransactionController(KafkaTemplate<String, String> kafka, ObjectMapper json,
                                 RedisRateLimiter limiter, FraudeProperties props) {
        this.kafka = kafka;
        this.json = json;
        this.limiter = limiter;
        this.props = props;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> ingest(@RequestHeader("X-Client-Id") String clientId,
                                    @Valid @RequestBody TransactionEvent event) {
        RedisRateLimiter.Decision decision = limiter.tryConsume("ingestion:" + clientId, props.rateLimit().ingestion());
        if (!decision.allowed()) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .header("Retry-After", String.valueOf(seconds(decision.retryAfter())))
                    .build();
        }

        event.toDomain(); // regras de domínio antes de aceitar: amanhã, não depois

        try {
            kafka.send(props.topics().transactions(), event.customerId(), json.writeValueAsString(event))
                    .get(3, TimeUnit.SECONDS);
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .header("Retry-After", "5")
                    .body(Map.of("erro", "broker indisponível, tente novamente"));
        }
        return ResponseEntity.accepted().body(Map.of("transactionId", event.transactionId()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Map<String, String>> invalid(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("erro", e.getMessage()));
    }

    private static long seconds(Duration d) {
        return Math.max(1, (long) Math.ceil(d.toMillis() / 1000.0));
    }
}
