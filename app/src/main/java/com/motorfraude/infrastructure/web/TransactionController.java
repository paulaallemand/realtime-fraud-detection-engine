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

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import tools.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/api/v1/transactions")
@Tag(name = "Transações", description = "Ingestão de transações para análise de fraude")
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

    @Operation(
            summary = "Envia uma transação para análise",
            description = "Responde 202 assim que o evento está gravado no Kafka. O veredito sai depois, "
                    + "de forma assíncrona, no tópico fraud-alerts.")
    @ApiResponses({
            @ApiResponse(responseCode = "401", description = "Chave ausente ou inválida para o X-Client-Id"),
            @ApiResponse(responseCode = "202", description = "Transação aceita",
                    content = @Content(schema = @Schema(implementation = Map.class),
                            examples = @ExampleObject(name = "aceita",
                                    value = "{\"transactionId\":\"5f1c2d3e-8a4b-4c6d-9e0f-1a2b3c4d5e6f\"}"))),
            @ApiResponse(responseCode = "400", description = "Dados inválidos (campo faltando, valor negativo, moeda fora do padrão ISO 4217)",
                    content = @Content(schema = @Schema(implementation = Map.class),
                            examples = @ExampleObject(name = "inválida",
                                    value = "{\"erro\":\"moeda deve ser ISO 4217 (3 letras maiúsculas): brl\"}"))),
            @ApiResponse(responseCode = "429", description = "Cliente excedeu o limite de requisições; repita após o tempo do cabeçalho Retry-After",
                    headers = @io.swagger.v3.oas.annotations.headers.Header(name = "Retry-After",
                            description = "Segundos até uma nova tentativa", schema = @Schema(type = "integer"))),
            @ApiResponse(responseCode = "503", description = "Kafka indisponível; a transação não foi gravada, repita após o tempo do cabeçalho Retry-After",
                    headers = @io.swagger.v3.oas.annotations.headers.Header(name = "Retry-After",
                            description = "Segundos até uma nova tentativa", schema = @Schema(type = "integer")),
                    content = @Content(schema = @Schema(implementation = Map.class),
                            examples = @ExampleObject(name = "kafka fora",
                                    value = "{\"erro\":\"broker indisponível, tente novamente\"}")))
    })
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> ingest(
            @Parameter(in = io.swagger.v3.oas.annotations.enums.ParameterIn.HEADER, required = true,
                    description = "Identificador do produtor (em produção virá do JWT)",
                    example = "pix-gateway")
            @RequestHeader("X-Client-Id") String clientId,
            @Parameter(in = io.swagger.v3.oas.annotations.enums.ParameterIn.HEADER, name = "X-API-Key",
                    required = true, description = "Chave do produtor informado em X-Client-Id")
            @RequestHeader(value = "X-API-Key", required = false) String apiKey,
            @Valid @RequestBody TransactionEvent event) {
        RedisRateLimiter.Decision decision = limiter.tryConsume("ingestion:" + clientId, props.rateLimit().ingestion());
        if (!decision.allowed()) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .header("Retry-After", String.valueOf(seconds(decision.retryAfter())))
                    .build();
        }

        event.toDomain();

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
