<div align="center">

![Motor de Detecção de Fraude](docs/banner.png)

![Java 21](https://img.shields.io/badge/Java-21-34508F?style=flat-square&labelColor=1F2937)
![Spring Boot 4.0](https://img.shields.io/badge/Spring_Boot-4.0-34508F?style=flat-square&labelColor=1F2937)
![Kafka 3.9](https://img.shields.io/badge/Kafka-3.9-34508F?style=flat-square&labelColor=1F2937)
![Redis 7.4](https://img.shields.io/badge/Redis-7.4-34508F?style=flat-square&labelColor=1F2937)
![PostgreSQL 16](https://img.shields.io/badge/PostgreSQL-16-34508F?style=flat-square&labelColor=1F2937)
![OpenAPI 3.1](https://img.shields.io/badge/OpenAPI-3.1-34508F?style=flat-square&labelColor=1F2937)
![78 testes](https://img.shields.io/badge/testes-78-34508F?style=flat-square&labelColor=1F2937)

**[Começando](#começando)** &nbsp;·&nbsp; **[API](#api-e-swagger)** &nbsp;·&nbsp; **[Arquitetura](#arquitetura)** &nbsp;·&nbsp; **[Regras](#regras-de-detecção)** &nbsp;·&nbsp; **[Resultados](#resultados-medidos)** &nbsp;·&nbsp; **[Limitações](#limitações)**

</div>

<br>

Motor que consome transações do Kafka, avalia regras de fraude e publica alertas em tempo real,
com estado de curto prazo no Redis, persistência no PostgreSQL e observabilidade com
OpenTelemetry. [Repositório no GitHub](https://github.com/paulaallemand/realtime-fraud-detection-engine).

<br>

| 🧩 Regras como dados | 🔁 Idempotência em camadas | 🛟 Degradação controlada |
|:---|:---|:---|
| Definições versionadas em JSON, recarregadas pelo tópico `rules` sem novo deploy | Produtor idempotente, deduplicação no Redis e `UNIQUE` no PostgreSQL | Redis fora gera avaliação parcial; Kafka fora devolve 503 e o outbox aguarda |

<br>

## Índice

- [Começando](#começando)
- [Uso](#uso)
- [Arquitetura](#arquitetura)
- [Duas réplicas e balanceamento](#duas-réplicas-e-balanceamento)
- [Regras de detecção](#regras-de-detecção)
- [Testes e carga](#testes-e-carga)
- [Resultados medidos](#resultados-medidos)
- [Estrutura do repositório](#estrutura-do-repositório)
- [Limitações](#limitações)
- [Referências](#referências)

<br>

## Começando

### Pré-requisitos

| Ferramenta | Versão | Verificação |
|:---|:---|:---|
| Java | 21 ou superior | `java -version` |
| Docker com Compose v2 | 6 a 8 GB de RAM disponíveis | `docker compose version` |
| Maven | não é necessário | o projeto usa o `./mvnw` |

### Como subir

**1. Clone o repositório**

```bash
git clone https://github.com/paulaallemand/realtime-fraud-detection-engine.git
```

**2. Suba a infraestrutura** (Kafka, Redis, PostgreSQL, Grafana e criação dos tópicos)

```bash
docker compose up -d
```

**3. Confira se tudo está `healthy`** (o `kafka-init` termina com código 0)

```bash
docker compose ps -a
```

**4. Rode a aplicação**, escolhendo um dos dois modos.

Uma instância, direto na máquina:

```bash
./mvnw -pl app -am spring-boot:run
```

Duas réplicas atrás do nginx, tudo em containers:

```bash
docker compose --profile app up -d --build
```

Para parar, use `docker compose --profile app down`. Acrescente `-v` para apagar os dados.

### No VS Code

1. Abra a pasta do projeto (`code .`).
2. Aceite as extensões recomendadas.
3. Ajuste o caminho do JDK 21 em `.vscode/settings.json`, se necessário.
4. Suba a infraestrutura com `docker compose up -d`.
5. Rode a configuração **Spring Boot (dev)** com F5.

<br>

## Uso

### API e Swagger

A documentação interativa fica em http://localhost:8080/swagger-ui.html e a especificação em
http://localhost:8080/v3/api-docs.

![Swagger UI com o endpoint de ingestão](docs/swagger.png)

Cada produtor se identifica com `X-Client-Id` e prova a identidade com `X-API-Key`. As chaves
abaixo são de desenvolvimento; no perfil `prod` elas vêm de variáveis de ambiente.

```bash
curl -i -X POST http://localhost:8080/api/v1/transactions \
  -H 'Content-Type: application/json' \
  -H 'X-Client-Id: pix-gateway' \
  -H 'X-API-Key: dev-pix-key' \
  -d '{"transactionId":"5f1c2d3e-8a4b-4c6d-9e0f-1a2b3c4d5e6f","customerId":"cliente-1","amount":"15000.00","currency":"BRL","merchantId":"m-1","merchantCategory":"5411","channel":"PIX","timestamp":"2026-12-03T12:00:00Z"}'
```

| Resposta | Quando |
|:---:|:---|
| `202` | Evento gravado no Kafka; o veredito sai no tópico de alertas |
| `400` | Dados inválidos |
| `401` | Chave ausente ou inválida para o `X-Client-Id` |
| `429` | Cliente acima do limite (cabeçalho `Retry-After`) |
| `503` | Kafka indisponível (cabeçalho `Retry-After`) |

### Tópicos Kafka

| Tópico | Partições locais | Uso |
|:---|:---:|:---|
| `transactions` | 12 | Eventos de transação, chave `customerId` (48 em produção) |
| `rules` | 1 | Definições de regras, compactado, chave `ruleId` |
| `fraud-alerts` | 12 | Alertas gerados pelo motor |
| `transactions-dlq` | 1 | Eventos inválidos ou que falharam em todas as tentativas |
| `fraud-alerts-dlq` | 1 | Alertas que esgotaram as tentativas |

### Endereços

| Serviço | Endereço |
|:---|:---|
| API (aplicação ou balanceador) | http://localhost:8080 |
| Health | http://localhost:8080/actuator/health |
| Métricas Prometheus | http://localhost:8080/actuator/prometheus |
| Grafana (`admin` / `admin`) | http://localhost:3000 |
| OTLP gRPC e HTTP | `localhost:4317` e `localhost:4318` |
| Kafka | `localhost:9092` |
| PostgreSQL (`fraude` / `fraude`) | `localhost:5432` |
| Redis | `localhost:6379` |

<br>

## Arquitetura

![Diagrama de arquitetura](docs/arquitetura.png)

### Caminho de uma transação

```mermaid
flowchart TD
    A[API REST ou tópico transactions] --> B{Já processada?}
    B -- sim --> Z[Ignora]
    B -- não --> C[Estado do cliente no Redis]
    C -- Redis fora --> D[Avaliação parcial]
    C --> E[Motor de regras]
    D --> E
    E -- score abaixo de 0,3 --> F[Sem alerta]
    E -- suspeita --> G[(Alerta e outbox no PostgreSQL)]
    G --> H[Despachantes com circuit breaker]
    H --> I[Tópico fraud-alerts]
    H --> J[Push e e-mail simulados]
    H -- tentativas esgotadas --> K[fraud-alerts-dlq]
```

| Severidade | Tópico `fraud-alerts` | Push | E-mail |
|:---|:---:|:---:|:---:|
| LOW | sim | não | não |
| MEDIUM | sim | sim | não |
| HIGH e CRITICAL | sim | sim | sim |

Os canais de push e e-mail são simulados: registram o envio em log, mas passam por limite de
taxa, bulkhead, timeout e circuit breaker próprios. Um canal com falha não atrasa os outros.

### Falhas no processamento

| Falha | Comportamento |
|:---|:---|
| Evento inválido | Vai direto para `transactions-dlq` |
| Erro que persiste | 4 novas tentativas com backoff e jitter, depois `transactions-dlq` |
| Banco indisponível | O consumidor insiste sem confirmar o offset; o evento espera no Kafka |
| Alerta que não consegue sair | Após 8 tentativas vai para a DLQ, e só é dado como morto quando o Kafka confirma |

### Módulos

| Módulo | Conteúdo |
|:---|:---|
| `domain` | Regras, modelo, portas e casos de uso em Java puro, sem Spring, Kafka, Redis ou JDBC no classpath |
| `app` | Adaptadores (REST, Kafka, Redis, PostgreSQL, canais) e a aplicação Spring Boot |

O arquivo [`.github/CODEOWNERS`](.github/CODEOWNERS) pede revisão do responsável em mudanças no
domínio. O login configurado é o do autor do repositório; para a regra valer, o branch `main`
precisa exigir revisão dos code owners, e o responsável precisa ter acesso de escrita.

<br>

## Duas réplicas e balanceamento

A aplicação não guarda estado local: janela e deduplicação ficam no Redis, alertas e outbox no
PostgreSQL e offsets no Kafka. Por isso qualquer réplica atende qualquer requisição.

| Entrada | Quem distribui | Quando uma réplica cai |
|:---|:---|:---|
| HTTP | nginx em round-robin | A requisição é repetida na outra réplica e a que falhou sai da rotação |
| Kafka | O próprio consumer group, com o assignor cooperative sticky | As partições passam para a réplica que ficou |

- **Round-robin, e não `least_conn`:** as requisições são curtas e parecidas, então a
  distribuição simples basta. `least_conn` compensa quando a duração varia muito.
- **Nada maior que isso:** Kubernetes e autoscaling acrescentariam operação sem ganho que dê
  para demonstrar localmente. Em produção, a evolução natural é escalar pelo consumer lag.
- **Health check:** o Docker verifica a prontidão de cada réplica. O nginx de código aberto só
  faz verificação passiva, ou seja, percebe a falha na própria requisição.
- **Outbox com várias réplicas:** cada despachante trava as linhas que está enviando
  (`FOR UPDATE SKIP LOCKED`). A entrega continua sendo ao menos uma vez: uma queda entre publicar
  e confirmar no banco pode repetir um alerta.
- **Repetir um `POST` é seguro:** o mesmo `transactionId` não gera alerta duplicado.
- **Limite de taxa:** o token bucket fica no Redis, então o limite vale para as réplicas somadas.
- **Queda brusca:** o Kafka só reatribui as partições depois do `session.timeout.ms` (10 s).
- **Teto do paralelismo:** réplicas além do número de partições ficam ociosas.

Para simular a queda de uma réplica:

```bash
docker stop motor-deteccao-fraude-app-2
```

<br>

## Regras de detecção

Cada regra ativa que dispara soma o seu peso. O total, limitado a 1, define a severidade:
LOW a partir de 0,3, MEDIUM de 0,5, HIGH de 0,7 e CRITICAL de 0,9. Abaixo de 0,3 não há alerta.

| Regra | Dispara quando | Peso | Por quê |
|:---|:---|:---:|:---|
| `valor-alto` | Valor acima de R$ 10.000 | 0,4 | Sinal simples de valor atípico |
| `velocidade-2min` | 5 ou mais transações em 2 minutos | 0,5 | Padrão de cartão clonado ou conta tomada |
| `desvio-perfil` | Mais de 5 vezes a média, com 5 ou mais no histórico | 0,3 | Valor atípico para aquele cliente |
| `lista-bloqueio` | Comerciante ou dispositivo bloqueado | 0,9 | Fraude já confirmada antes |
| `ecommerce-dispositivo-novo` | E-commerce acima de R$ 3.000 em dispositivo nunca visto | 0,3 | A combinação é mais específica que cada parte |

As definições são dados: as iniciais ficam no PostgreSQL com versão, e versões novas publicadas
no tópico `rules` passam a valer sem reiniciar. Os operadores são `AMOUNT_ABOVE`, `VELOCITY`, `PROFILE_DEVIATION`, `BLOCKLIST`,
`CHANNEL_IN`, `KNOWN_DEVICE`, `ALL_OF`, `ANY_OF` e `NOT`. O modo `SHADOW` avalia uma regra nova
sem que ela entre no score. A janela é deslizante e exata, num sorted set do Redis.

### Calibração com dados sintéticos

O teste `CalibrationTest` gera tráfego com semente fixa (fraudes de teste de cartão, conta
tomada, esvaziamento por Pix e lista de bloqueio, além de comportamentos legítimos parecidos com
fraude), aplica as regras reais da migração e busca outras combinações de pesos. Na amostra de
validação, com 81.869 transações e 622 fraudulentas:

| Limiar de score | Precisão | Recall por transação | Episódios de fraude detectados | Falso positivo |
|:---|---:|---:|---:|---:|
| 0,3 (gera alerta) | 18% | 68% | 100% | 2,4% |
| 0,5 (envia push) | 27% | 60% | 93% | 1,2% |
| 0,7 (envia e-mail) | 22% | 15% | 35% | 0,4% |
| 0,9 (CRITICAL) | 64% | 2% | 8% | 0,01% |

**Os pesos foram mantidos.** No limiar de 0,5, nenhuma das 6.561 combinações testadas superou os
pesos atuais em F1. No limiar de 0,3, reduzir `desvio-perfil` e `ecommerce-dispositivo-novo`
para 0,2 cortaria o falso positivo pela metade, mas perderia cerca de 7% dos episódios, e um
alerta LOW não chega ao cliente.

> Os dados e os rótulos são inventados. Esses números mostram como as regras se comportam sob as
> premissas do gerador, e não a qualidade da detecção em produção, que exigiria o retorno do time
> antifraude sobre alertas reais.

<br>

## Testes e carga

Antes de confiar no motor, a gente testa: um comando roda tudo, e a tabela abaixo conta o que
cada camada confere. Se algo quebrar, ela já ajuda a saber por onde começar a procurar.

```bash
./mvnw test
```

| Camada | O que a gente confere | Execuções | Precisa de Docker |
|:---|:---|:---:|:---:|
| Domínio | Cada regra dispara quando deve, e só quando deve; a nota de risco fecha; o mesmo evento não vira dois alertas | 57 | não |
| Unitários da aplicação | Cada cliente só entra com a própria chave; com o Redis fora, o limite libera em vez de travar | 2 | não |
| Integração | Contrato da API, o alerta do começo ao fim e o que acontece quando algo falha, com Kafka, Redis e Postgres de verdade | 18 | sim |
| Calibração | Se os pesos das regras continuam fazendo sentido em um tráfego inventado por nós | 1 | não |

São 78 execuções vindas de 67 métodos: algumas rodam a mesma checagem com entradas diferentes. Os
testes de integração dividem um único contexto Spring e um único conjunto de containers, então você
paga essa subida uma vez só. Eles são os mais demorados, mas valem o café: foi um deles que
mostrou, na prática, o mesmo alerta saindo repetido quando duas instâncias disputavam a fila.

Quer ver o relatório da calibração?

```bash
./mvnw -pl app -am test -Dtest=CalibrationTest -Dsurefire.failIfNoSpecifiedTests=false
```

Para o teste de carga, o k6 roda em um container, então não precisa instalar nada. Dá para
ajustar `BASE_URL`, `TPS`, `DURACAO`, `CLIENTES` e `API_KEY`:

```bash
docker run --rm -i --add-host=host.docker.internal:host-gateway -e BASE_URL=http://host.docker.internal:8080 -e TPS=150 grafana/k6:1.8.3 run - < infra/k6/carga.js
```

Um detalhe que pega muita gente: o k6 não mostra o tempo até o alerta, porque a API responde
202 e o resto acontece depois. Quem mede esse tempo é a própria aplicação, na métrica
`fraud.detection.latency`, que aparece no Grafana.

<br>

## Resultados medidos

Medidos num notebook de 8 GB, com o Docker limitado a 4 GB e o gerador de carga na mesma
máquina. **Não representam produção**, e os 25 mil TPS do enunciado não foram medidos.

### Duas réplicas, 150 TPS, 90 segundos por rodada

Latência contada do horário da transação até o alerta publicado (meta: 500 ms).

| Cenário | Erros HTTP | Alerta p95 | Alerta p99 | Alertas duplicados no tópico |
|:---|:---|:---|:---|:---:|
| Estável | 0 em 13.046 | 727 ms | 2,2 s | 0 de 573 |
| `docker stop` de uma réplica | 0 em 13.413 | 180 ms | 969 ms | 0 de 898 |
| `docker kill` de uma réplica | 0 em 13.479 | 2,5 s | 10,5 s | 0 de 628 |

Em todas as rodadas o atraso do consumidor voltou a zero, nenhum alerta ficou pendente e a DLQ
de entrada permaneceu vazia. **A detecção continua com uma réplica a menos, mas a meta de 500 ms
não é garantida**, principalmente na queda brusca. É uma rodada por cenário, e a variação nesta
máquina é alta: a rodada estável saiu pior que a de `docker stop`, e rodadas anteriores de
`docker stop` chegaram a p99 de 12,5 s.

### Uma instância e dependência fora

| Cenário | Resultado |
|:---|:---|
| Ingestão REST a 300 TPS | 0% de erro; p95 da API abaixo de 50 ms |
| Alerta a 300 TPS, três rodadas, medido antes dos canais e da autenticação | p95 de 167 a 264 ms; p99 de 279 a 470 ms |
| Kafka parado durante o envio, uma instância | API responde 503 em cerca de 2 s; o circuit breaker abre e, com o Kafka de volta, os 40 alertas retidos são enviados |

<br>

## Estrutura do repositório

```text
domain/                módulo do domínio (Java puro, sem Spring)
app/                   módulo da aplicação (adaptadores, configuração, Flyway)
infra/kafka/           script de criação dos tópicos
infra/nginx/           configuração do balanceador
infra/k6/              script de carga
docs/                  imagens deste README e JSON Schemas dos eventos
docker-compose.yml     infraestrutura local e réplicas
.github/CODEOWNERS     revisão do domínio
```

<br>

## Limitações

- Kafka, Redis, PostgreSQL e nginx rodam em instância única; só a aplicação tem réplicas.
- Sem TLS, sem criptografia em repouso e sem tratamento de LGPD implementado.
- A autenticação é por API key estática, sem rotação.
- Push e e-mail são simulados.
- Não há API para administrar regras, e uma versão publicada no tópico não é gravada no banco.
- Logs não são enviados ao Grafana; só métricas e traces.
- Pesos e limiares foram avaliados só com dados sintéticos.
- As regras somam pesos sem modelar correlação, e não há conversão de moeda.
- A carga medida é baixa em relação ao enunciado. A 300 TPS com duas réplicas em containers,
  uma rodada saturou este notebook.

<br>

## Referências

> **[matiassingers/awesome-readme](https://github.com/matiassingers/awesome-readme)**: lista
> curada de READMEs que serviu de referência para a organização e o visual deste documento.

Também usado como modelo:
[othneildrew/Best-README-Template](https://github.com/othneildrew/Best-README-Template).

Logotipos do diagrama de arquitetura: [Devicon](https://github.com/devicons/devicon), licença MIT,
Copyright (c) 2015 konpa. As marcas pertencem aos respectivos donos.

---

Readme feito com auxílio do Claude (Anthropic)
