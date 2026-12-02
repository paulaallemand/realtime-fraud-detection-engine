# Motor de Detecção de Fraude

Motor de detecção de transações suspeitas em tempo real. Consome eventos de transação
do Kafka, avalia regras de fraude e publica alertas, com estado de curto prazo no Redis,
persistência no PostgreSQL e observabilidade ponta a ponta com OpenTelemetry.

**Stack:** Java 21 · Spring Boot 4.0 · Apache Kafka (KRaft) · Redis 7.4 · PostgreSQL 16 ·
Flyway · Resilience4j · Micrometer + OpenTelemetry · Grafana LGTM

## Pré-requisitos

- Java 21+ (`java -version`)
- Docker com Docker Compose v2 (`docker compose version`), com 6–8 GB de RAM disponíveis
- Maven não é necessário: o projeto usa o Maven Wrapper (`./mvnw`)

## Como subir

```bash
# 1. Infraestrutura (Kafka, Redis, PostgreSQL, Grafana LGTM) e criação dos tópicos
docker compose up -d

# 2. Acompanhar até todos ficarem "healthy" (kafka-init deve sair com código 0)
docker compose ps -a

# 3. Aplicação
./mvnw spring-boot:run
```

Para parar: `docker compose down` (mantém os dados) ou `docker compose down -v` (apaga volumes).

### No VS Code

1. Abra a pasta do projeto (`code .` ou File → Open Folder).
2. Aceite instalar as **extensões recomendadas** (definidas em `.vscode/extensions.json`):
   Extension Pack for Java, Spring Boot Extension Pack e Docker.
3. Espere o Java carregar o projeto (barra de status inferior). O JDK 21 está configurado
   em `.vscode/settings.json`; ajuste o caminho se o seu JDK estiver em outro lugar.
4. Suba a infraestrutura com `docker compose up -d`.
5. **Aplicação:** painel *Run and Debug* → configuração **Spring Boot (dev)** → ▶ (F5).
6. **Testes:** painel *Testing* (ícone de frasco) ou, no terminal, `./mvnw test`.
   Os testes de integração usam Testcontainers e precisam do Docker rodando.

### Tópicos Kafka

| Tópico             | Partições (local) | Configuração          | Uso                                   |
|--------------------|-------------------|-----------------------|---------------------------------------|
| `transactions`     | 12 (48 em prod)   | —                     | Eventos de transação, chave `customerId` |
| `rules`            | 1                 | `cleanup.policy=compact` | Definições de regras, chave `ruleId` |
| `fraud-alerts`     | 12                | —                     | Alertas gerados pelo motor            |
| `fraud-alerts-dlq` | 1                 | —                     | Mensagens que falharam no processamento |

Listar os tópicos:

```bash
docker compose exec kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --list
```

## URLs

| Serviço                | URL                                         |
|------------------------|---------------------------------------------|
| Aplicação              | http://localhost:8080                        |
| Health                 | http://localhost:8080/actuator/health        |
| Métricas (Prometheus)  | http://localhost:8080/actuator/prometheus    |
| Grafana (admin/admin)  | http://localhost:3000                        |
| OTLP gRPC / HTTP       | localhost:4317 / localhost:4318              |
| Kafka                  | localhost:9092                               |
| PostgreSQL             | localhost:5432 (banco `fraude`, usuário/senha `fraude`) |
| Redis                  | localhost:6379                               |

## Estrutura

```
docker-compose.yml          infraestrutura local
infra/kafka/                script de criação dos tópicos
src/main/resources/         application.yml e migrações Flyway
docs/adr/                   registros de decisão de arquitetura
docs/contracts/             JSON Schemas dos eventos
```

## Arquitetura

_A preencher._

## Decisões

_A preencher. Decisões formais ficam em [`docs/adr/`](docs/adr/)._

## Testes

_A preencher._

## Limitações

_A preencher._
