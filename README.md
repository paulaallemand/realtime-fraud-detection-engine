<div align="center">

![Motor de Detecção de Fraude](docs/banner.png)

![Java 21](https://img.shields.io/badge/Java-21-0033FF?style=flat-square&labelColor=000D3C)
![Spring Boot 4.0](https://img.shields.io/badge/Spring_Boot-4.0-0033FF?style=flat-square&labelColor=000D3C)
![Kafka 3.9](https://img.shields.io/badge/Kafka-3.9-0033FF?style=flat-square&labelColor=000D3C)
![Redis 7.4](https://img.shields.io/badge/Redis-7.4-0033FF?style=flat-square&labelColor=000D3C)
![PostgreSQL 16](https://img.shields.io/badge/PostgreSQL-16-0033FF?style=flat-square&labelColor=000D3C)
![OpenAPI 3.1](https://img.shields.io/badge/OpenAPI-3.1-0033FF?style=flat-square&labelColor=000D3C)
![testes 95](https://img.shields.io/badge/testes-95-0033FF?style=flat-square&labelColor=000D3C)

[Começando](#começando) · [API](#api-e-swagger) · [Arquitetura](#arquitetura) · [Resultados](#resultados-medidos) · [Limitações](#limitações)

</div>

[Repositório](https://github.com/paulaallemand/realtime-fraud-detection-engine) do motor de detecção de transações suspeitas em tempo real. Consome eventos de transação do Kafka,
avalia regras de fraude e publica alertas, com estado de curto prazo no Redis, persistência no
PostgreSQL e observabilidade com OpenTelemetry.

| Regras como dados | Idempotência em camadas | Degradação controlada |
|---|---|---|
| Definições versionadas em JSON, recarregadas pelo tópico `rules` sem novo deploy | Produtor idempotente, deduplicação no Redis e `UNIQUE` no PostgreSQL | Redis fora gera avaliação parcial; Kafka fora devolve 503 e o outbox aguarda |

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
- [Resultados medidos](#resultados-medidos)
- [Estrutura do repositório](#estrutura-do-repositório)
- [Limitações](#limitações)
- [Referências](#referências)

## Começando

### Pré-requisitos

- Java 21+ (`java -version`)
- Docker com Docker Compose v2 (`docker compose version`), com 6–8 GB de RAM disponíveis
- Maven não é necessário: o projeto usa o Maven Wrapper (`./mvnw`)

### Como subir

```bash
git clone https://github.com/paulaallemand/realtime-fraud-detection-engine.git
```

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

![Swagger UI com o endpoint de ingestão](docs/swagger.png)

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

![Diagrama de arquitetura](docs/arquitetura.png)

Um evento de transação entra pelo Kafka (tópico `transactions`, chave `customerId`) ou pela API
REST, que responde 202 e publica no mesmo tópico. O consumidor avalia as regras em memória,
consulta o Redis para o estado do cliente (janela de velocidade e perfil) e grava o alerta e o
outbox numa transação do PostgreSQL. Um despachante publica o alerta em `fraud-alerts`, com
circuit breaker e retry com jitter.

O projeto é um Maven multi-módulo, sem publicação de artefatos:

- `domain`: regras, modelo, portas e casos de uso em Java puro. Não tem Spring, Kafka, Redis
  nem JDBC no classpath, então uma dependência indevida nem compila.
- `app`: adaptadores (REST, Kafka, Redis, PostgreSQL) e a aplicação Spring Boot.

### Caminho de uma transação

```mermaid
%%{init: {'theme':'base','themeVariables':{'primaryColor':'#e5ecff','primaryBorderColor':'#0033ff','primaryTextColor':'#000d3c','lineColor':'#000d3c'}}}%%
flowchart LR
    A[API REST ou tópico transactions] --> B{Já processada?}
    B -- sim --> Z[Ignora]
    B -- não --> C[Estado do cliente no Redis]
    C -- Redis fora --> D[Avaliação parcial]
    C --> E[Motor de regras]
    D --> E
    E -- score abaixo de 0,3 --> F[Sem alerta]
    E -- suspeita --> G[(Alerta e outbox no PostgreSQL)]
    G --> H[Despachante com circuit breaker]
    H --> I[Tópico fraud-alerts]
    H -- tentativas esgotadas --> J[fraud-alerts-dlq]
```

## Proteção do domínio

O arquivo [`.github/CODEOWNERS`](.github/CODEOWNERS) exige revisão do responsável para mudanças
em `domain/`. O login `@paulaallemand` é um exemplo e deve ser trocado por quem for revisar; para
valer, a pessoa precisa de acesso de escrita ao repositório e a proteção do branch `main` precisa
exigir revisão dos code owners.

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

## Resultados medidos

Medidos em um notebook, com uma instância da aplicação e a infraestrutura no Docker. Não
representam produção.

| Cenário | Resultado |
|---|---|
| Ingestão REST a 300 TPS | 0% de erro; p95 da API abaixo de 50 ms |
| Horário da transação até o alerta publicado, 300 TPS, três rodadas | p95 entre 167 e 264 ms; p99 entre 279 e 470 ms (meta: 500 ms) |
| Kafka parado durante o envio | API responde 503 em cerca de 2 s; o circuit breaker abre e, com o Kafka de volta, os 40 alertas retidos são enviados |

Os 25 mil TPS do enunciado não foram medidos.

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

Organização e visual inspirados nos exemplos de
[matiassingers/awesome-readme](https://github.com/matiassingers/awesome-readme) e no modelo
[othneildrew/Best-README-Template](https://github.com/othneildrew/Best-README-Template)
(cabeçalho centralizado, badges, índice, instruções de uso e capturas de tela).

---

Readme feito com auxílio do Claude (Anthropic)
