# Motor de Detecção de Fraude

Motor de detecção de transações suspeitas em tempo real. Consome eventos de transação
do Kafka, avalia regras de fraude e publica alertas, com estado de curto prazo no Redis,
persistência no PostgreSQL e observabilidade ponta a ponta com OpenTelemetry.

**Stack:** Java 21 · Spring Boot 4.0 · Apache Kafka (KRaft) · Redis 7.4 · PostgreSQL 16 ·
Flyway · Resilience4j · springdoc-openapi · Micrometer + OpenTelemetry · Grafana LGTM

![Diagrama de arquitetura](docs/arquitetura.png)

## Índice

- [Começando](#começando)
  - [Pré-requisitos](#pré-requisitos)
  - [Como subir](#como-subir)
  - [No VS Code](#no-vs-code)
- [Uso](#uso)
  - [API e Swagger](#api-e-swagger)
  - [Tópicos Kafka](#tópicos-kafka)
  - [URLs](#urls)
- [Arquitetura](#arquitetura)
- [Proteção do domínio](#proteção-do-domínio)
- [Decisões](#decisões)
- [Testes e carga](#testes-e-carga)
- [Estrutura do repositório](#estrutura-do-repositório)
- [Limitações](#limitações)
- [Referências](#referências)

## Começando

### Pré-requisitos

- Java 21+ (`java -version`)
- Docker com Docker Compose v2 (`docker compose version`), com 6–8 GB de RAM disponíveis
- Maven não é necessário: o projeto usa o Maven Wrapper (`./mvnw`)

### Como subir

Infraestrutura (Kafka, Redis, PostgreSQL, Grafana LGTM) e criação dos tópicos:

```bash
docker compose up -d
```

Acompanhe até todos ficarem `healthy` (o `kafka-init` deve sair com código 0):

```bash
docker compose ps -a
```

Aplicação:

```bash
./mvnw -pl app -am spring-boot:run
```

Para parar: `docker compose down` (mantém os dados) ou `docker compose down -v` (apaga os volumes).

### No VS Code

1. Abra a pasta do projeto (`code .` ou File → Open Folder).
2. Aceite instalar as extensões recomendadas (`.vscode/extensions.json`).
3. Espere o Java carregar o projeto. O JDK 21 está configurado em `.vscode/settings.json`;
   ajuste o caminho se o seu JDK estiver em outro lugar.
4. Suba a infraestrutura com `docker compose up -d`.
5. Aplicação: painel *Run and Debug*, configuração **Spring Boot (dev)**, F5.
6. Testes: painel *Testing* ou `./mvnw test`.

## Uso

### API e Swagger

Com a aplicação no ar, a documentação interativa fica em
http://localhost:8080/swagger-ui.html e a especificação em
http://localhost:8080/v3/api-docs.

Enviar uma transação:

```bash
curl -i -X POST http://localhost:8080/api/v1/transactions -H 'Content-Type: application/json' -H 'X-Client-Id: pix-gateway' -d '{"transactionId":"5f1c2d3e-8a4b-4c6d-9e0f-1a2b3c4d5e6f","customerId":"cliente-1","amount":"15000.00","currency":"BRL","merchantId":"m-1","merchantCategory":"5411","channel":"PIX","timestamp":"2026-12-03T12:00:00Z"}'
```

| Resposta | Quando                                                        |
|----------|---------------------------------------------------------------|
| 202      | Evento gravado no Kafka; o veredito sai no tópico de alertas  |
| 400      | Dados inválidos                                               |
| 429      | Cliente acima do limite (cabeçalho `Retry-After`)             |
| 503      | Kafka indisponível (cabeçalho `Retry-After`)                  |

### Tópicos Kafka

| Tópico             | Partições (local) | Configuração             | Uso                                       |
|--------------------|-------------------|--------------------------|-------------------------------------------|
| `transactions`     | 12 (48 em prod)   |                          | Eventos de transação, chave `customerId`  |
| `rules`            | 1                 | `cleanup.policy=compact` | Definições de regras, chave `ruleId`      |
| `fraud-alerts`     | 12                |                          | Alertas gerados pelo motor                |
| `transactions-dlq` | 1                 |                          | Eventos de entrada inválidos              |
| `fraud-alerts-dlq` | 1                 |                          | Alertas que esgotaram as tentativas       |

```bash
docker compose exec kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --list
```

### URLs

| Serviço                | URL                                                     |
|------------------------|---------------------------------------------------------|
| Aplicação              | http://localhost:8080                                   |
| Swagger UI             | http://localhost:8080/swagger-ui.html                   |
| Health                 | http://localhost:8080/actuator/health                   |
| Métricas (Prometheus)  | http://localhost:8080/actuator/prometheus               |
| Grafana (admin/admin)  | http://localhost:3000                                   |
| OTLP gRPC / HTTP       | localhost:4317 / localhost:4318                         |
| Kafka                  | localhost:9092                                          |
| PostgreSQL             | localhost:5432 (banco `fraude`, usuário/senha `fraude`) |
| Redis                  | localhost:6379                                          |

## Arquitetura

Um evento de transação entra pelo Kafka (tópico `transactions`, chave `customerId`) ou pela API
REST, que responde 202 e publica no mesmo tópico. O consumidor avalia as regras em memória,
consulta o Redis para o estado do cliente (janela de velocidade e perfil) e grava o alerta e o
outbox numa transação do PostgreSQL. Um despachante publica o alerta em `fraud-alerts`, com
circuit breaker e retry com jitter.

O projeto é um Maven multi-módulo, sem publicação de artefatos:

- `domain`: regras, modelo, portas e casos de uso em Java puro. Não tem Spring, Kafka, Redis
  nem JDBC no classpath, então uma dependência indevida nem compila.
- `app`: adaptadores (REST, Kafka, Redis, PostgreSQL) e a aplicação Spring Boot.

## Proteção do domínio

O arquivo [`.github/CODEOWNERS`](.github/CODEOWNERS) exige revisão do responsável para mudanças
em `domain/`. Para valer, troque `SEU-USUARIO-GITHUB` pelo seu login e ative no GitHub, na
proteção do branch `main`, a opção de exigir revisão dos code owners.

## Decisões

Decisões formais ficam em [`docs/adr/`](docs/adr/). As regras, seus pesos e limiares estão em
[`docs/regras.md`](docs/regras.md).

## Testes e carga

```bash
./mvnw test
```

- Unitários (módulo `domain`): condições de regra, score, severidade, ID
  determinístico do alerta e o caso de uso com Redis e Postgres falsos.
- Integração com Testcontainers (Kafka, Redis e PostgreSQL reais): fluxo ponta a ponta,
  reentrega sem alerta duplicado, API REST (202, 400, 415, 429, 503), velocidade com estado
  real, DLQ e recarga de regra sem reiniciar. Precisam do Docker rodando.

Carga com k6: veja [`infra/k6/README.md`](infra/k6/README.md).

## Estrutura do repositório

```
docker-compose.yml          infraestrutura local
infra/kafka/                script de criação dos tópicos
infra/k6/                   script de carga
domain/                     módulo do domínio (Java puro)
app/                        módulo da aplicação (adaptadores, application.yml, Flyway)
.github/CODEOWNERS          revisão obrigatória do domínio
docs/adr/                   registros de decisão de arquitetura
docs/contracts/             JSON Schemas dos eventos
```

## Limitações

- Infraestrutura em instância única no Docker Compose: Kafka, Redis e PostgreSQL sem réplica.
- Canais externos (push e e-mail) não estão implementados.
- Os pesos e limiares das regras são pontos de partida, não calibrados com dados reais.
- Sem conversão de moeda: transações em outra moeda não disparam a regra de valor.
- Carga: o k6 mede a vazão de uma instância. Os 25 mil TPS do enunciado são uma extrapolação
  horizontal, não um teste medido.
- Sem autenticação nem TLS: a API aceita o cabeçalho `X-Client-Id` sem validar a origem.

## Referências

A organização deste README (índice, visão geral com diagrama, instruções curtas para subir,
exemplos de uso e links para documentos detalhados) segue as recomendações reunidas em
[matiassingers/awesome-readme](https://github.com/matiassingers/awesome-readme).
