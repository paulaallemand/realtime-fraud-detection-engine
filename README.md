<div align="center">

![Motor de Detecção de Fraude](docs/banner.png)

![Java 21](https://img.shields.io/badge/Java-21-34508F?style=flat-square&labelColor=1F2937)
![Spring Boot 4.0](https://img.shields.io/badge/Spring_Boot-4.0-34508F?style=flat-square&labelColor=1F2937)
![Kafka 3.9](https://img.shields.io/badge/Kafka-3.9-34508F?style=flat-square&labelColor=1F2937)
![Redis 7.4](https://img.shields.io/badge/Redis-7.4-34508F?style=flat-square&labelColor=1F2937)
![PostgreSQL 16](https://img.shields.io/badge/PostgreSQL-16-34508F?style=flat-square&labelColor=1F2937)
![OpenAPI 3.1](https://img.shields.io/badge/OpenAPI-3.1-34508F?style=flat-square&labelColor=1F2937)
![80 testes](https://img.shields.io/badge/testes-80-34508F?style=flat-square&labelColor=1F2937)

**[Começando](#começando)** &nbsp;·&nbsp; **[API](#api-e-swagger)** &nbsp;·&nbsp; **[Arquitetura](#arquitetura)** &nbsp;·&nbsp; **[Regras](#regras-de-detecção)** &nbsp;·&nbsp; **[Resultados](#resultados-medidos)** &nbsp;·&nbsp; **[Segurança](#segurança-e-lgpd)** &nbsp;·&nbsp; **[Limitações](#limitações)**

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
- [O que a carga nos ensinou](#o-que-a-carga-nos-ensinou)
- [Demo leve em um notebook de 8 GB](#demo-leve-em-um-notebook-de-8-gb)
- [Resultados medidos](#resultados-medidos)
- [Vazão: o medido e a conta](#vazão-o-medido-e-a-conta)
- [Segurança e LGPD](#segurança-e-lgpd)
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

**2. Suba a infraestrutura** (Kafka, Redis, PostgreSQL e criação dos tópicos)

```bash
docker compose up -d
```

Quer o painel junto? O Grafana é opcional, porque é ele quem mais pesa:

```bash
docker compose --profile grafana up -d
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

Tudo em containers, com uma réplica atrás do nginx e o painel (é o modo da demo):

```bash
docker compose --profile demo --profile grafana up -d --build
```

Com duas réplicas:

```bash
APP_REPLICAS=2 docker compose --profile demo --profile grafana up -d --build
```

Para parar, use `docker compose --profile demo --profile grafana down`. Acrescente `-v` para apagar os dados.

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
| Painel do motor no Grafana (perfil `grafana`) | http://localhost:3000/d/motor-fraude |
| OTLP gRPC e HTTP | `localhost:4317` e `localhost:4318` |
| Kafka | `localhost:9092` |
| PostgreSQL (`fraude` / `fraude`) | `localhost:5432` |
| Redis | `localhost:6379` |

No painel, os cards do topo mostram o que pede atenção primeiro: alertas por severidade na última
hora, o que está parado no outbox ou foi para a DLQ, circuit breakers abertos, p95 e p99 do alerta
com a linha dos 500 ms, respostas 429 e 503 e a fila no Kafka. As contagens por hora são
estimativas a partir de contadores; o número exato está no banco.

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

Para simular a queda de uma réplica (com `APP_REPLICAS=2`):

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
| Unitários da aplicação | Máscara de dados pessoais e API key | 4 | não |
| Integração | Contrato da API, o alerta do começo ao fim e o que acontece quando algo falha, com Kafka, Redis e Postgres de verdade | 18 | sim |
| Calibração | Se os pesos das regras continuam fazendo sentido em um tráfego inventado por nós | 1 | não |

São 80 execuções vindas de 68 métodos: algumas rodam a mesma checagem com entradas diferentes. Os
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

## O que a carga nos ensinou

> [!IMPORTANT]
> **Threads virtuais e o cliente do Kafka não combinaram no Java 21.** Se for para comentar uma
> coisa só sobre este projeto, que seja essa.

Ligar threads virtuais é uma linha de configuração, e parecia só ganho. Mas os consumidores do
Kafka passaram a rodar nelas e, no Java 21, quem bloqueia dentro de um `synchronized` fica preso
ao processador. O cliente do Kafka faz isso, e eram 12 consumidores para 8 processadores. Sobrava
pouco ou nada para atender a API.

| O que vimos | Como confirmamos | O que fizemos |
|:---|:---|:---|
| A aplicação subiu e ficou mais de 6 minutos sem responder nem o health check | `-Djdk.tracePinnedThreads` apontou os consumidores presos no cliente do Kafka | Consumidores em threads comuns; a API continua em threads virtuais |
| O tópico de regras tinha 6 consumidores para 1 partição | Leitura dos threads da aplicação | Um consumidor só |

Há um teste que falha se um consumidor voltar a rodar em thread virtual.

A lentidão que vimos nas primeiras cargas tinha também outra causa: o notebook sem memória
sobrando. Não separamos quanto cada uma pesava.

**Sobre alertas repetidos:** a entrega é ao menos uma vez. Numa rodada com a máquina saturada, um
envio estourou o tempo de espera, foi reenviado, e o mesmo alerta apareceu duas vezes no tópico.
Quem consome deve ignorar um `alertId` que já viu.

<br>

## Demo leve em um notebook de 8 GB

Uma réplica por padrão, Kafka e aplicação com a memória do Java limitada, teto de memória em cada
container e Grafana só quando você pedir.

| Medida com `docker stats` | Antes: 2 réplicas, sem limites no Kafka | Leve: 1 réplica |
|:---|:---:|:---:|
| Containers em repouso, com Grafana | 2,2 GB | 1,6 GB |
| Containers sob 150 TPS, com Grafana | 2,4 GB | 1,9 GB |
| Containers sob 150 TPS, sem Grafana | não medido | 1,2 GB |

No modo leve sob carga: aplicação com cerca de 570 MB, Grafana (que inclui Prometheus) 740 MB,
Kafka 450 MB, Redis 60 MB, PostgreSQL 45 MB, nginx 8 MB e o k6, quando rodando, 40 MB. No macOS,
a máquina virtual do Docker ocupou de 3,0 a 3,5 GB, contra 4,1 GB antes.

Antes de apresentar, três coisas que fizeram diferença por aqui: notebook na tomada, o que não for
usar fechado, e uma carga curta de aquecimento. A primeira rodada logo depois de subir foi a pior.

<br>

## Resultados medidos

Medidos num notebook de 8 GB, com o Docker limitado a 4 GB e o gerador de carga na mesma
máquina. **Não representam produção.** Latência contada do horário da transação até o alerta
publicado (meta: 500 ms).

### Uma réplica no modo leve, 60 segundos por rodada

| Cenário | Erros HTTP | Alerta p95 | Alerta p99 | Alertas duplicados no tópico |
|:---|:---|:---|:---|:---:|
| 50 TPS, primeira rodada depois de subir | 0 em 2.691 | 15,3 s | 16,2 s | 0 de 33 |
| 50 TPS, com Grafana | 0 em 3.001 | 261 ms | 725 ms | 0 de 67 |
| 150 TPS, com Grafana | 0 em 8.918 | 504 ms | 1,1 s | 0 de 129 |
| 150 TPS, com Grafana, repetição | 0 em 8.950 | 304 ms | 509 ms | 0 de 168 |
| 150 TPS, sem Grafana | 0 em 8.883 | 1,6 s | 3,6 s | 0 de 248 |

### Duas réplicas no modo leve, 150 TPS, 90 segundos por rodada

| Cenário | Erros HTTP | Alerta p95 | Alerta p99 | Alertas duplicados no tópico |
|:---|:---|:---|:---|:---:|
| Estável | 0 em 13.117 | 2,5 s | 3,0 s | 0 de 275 |
| `docker stop` de uma réplica | 0 em 13.384 | 4,5 s | 7,2 s | 0 de 524 |
| `docker kill` de uma réplica | 0 em 13.038 | 14,5 s | 16,7 s | 0 de 263 |

Nenhum alerta ficou pendente e o atraso do consumidor voltou a zero. **A meta de 500 ms só foi
atingida no p95 com uma réplica já aquecida, e não é garantida.** Neste notebook, a segunda
réplica disputa memória e processador e piora a latência; ela serve para mostrar que a detecção
continua quando uma cai. São poucas rodadas e a variação é alta: sem o Grafana, uma rodada saiu
pior do que com ele.

### Uma instância e dependência fora

| Cenário | Resultado |
|:---|:---|
| Ingestão REST a 300 TPS, medido antes da correção das threads | 0% de erro; p95 da API abaixo de 50 ms |
| Alerta a 300 TPS, três rodadas, medido antes dos canais e da autenticação | p95 de 167 a 264 ms; p99 de 279 a 470 ms |
| Kafka parado durante o envio, uma instância, antes da correção das threads | API responde 503 em cerca de 2 s; o circuit breaker abre e, com o Kafka de volta, os 40 alertas retidos são enviados |

<br>

## Vazão: o medido e a conta

O enunciado pede 8 mil TPS de média e 25 mil de pico. Isso **não cabe neste notebook e não foi
medido**. O que dá para fazer com honestidade é medir o teto daqui e mostrar a conta a partir dele.

### O que foi medido

Rampa com k6 em taxa constante, 60 segundos por degrau, modo leve sem Grafana, Mac na tomada e já
usando bastante disco como memória. Kafka, Redis, PostgreSQL e o próprio k6 disputam os mesmos 8
processadores.

**Uma réplica, 10 mil clientes.** Com poucos clientes para tanta transação, a regra de velocidade
dispara muito: os alertas passam de 3% para metade do tráfego.

| Alvo | Aceito pela API | Erros HTTP | Alerta p95 | Alerta p99 | Viraram alerta |
|:---|:---|:---|:---|:---|:---|
| 150 TPS | 150 | 0% | 309 ms | 519 ms | 3% |
| 300 TPS | 293 | 1,5% | 451 ms | 2,5 s | 6% |
| 450 TPS | 444 | 0% | 3,3 s | 4,6 s | 19% |
| 600 TPS | 584 | 0,4% | 13 s | 15 s | 32% |
| 800 TPS | 560 | 2,6%, e 12.765 nem saíram do k6 | 77 s | 86 s | 51% |

**Uma réplica, 1 milhão de clientes**, com cerca de 1% virando alerta, mais perto da vida real:

| Alvo | Aceito pela API | Erros HTTP | Alerta p95 | Alerta p99 |
|:---|:---|:---|:---|:---|
| 300 TPS | 299 | 0% | 513 ms | 682 ms |
| 450 TPS | 445 | 0% | 7,5 s | 8,8 s |
| 600 TPS | 593 | 0,4% | 154 ms | 635 ms |

A rodada de 450 saiu pior que a de 600: é uma rodada por degrau numa máquina no limite, então leia
como ordem de grandeza.

**Duas réplicas, 10 mil clientes**, não melhoraram nada aqui:

| Alvo | Aceito pela API | Erros HTTP | Alerta p95 |
|:---|:---|:---|:---|
| 150 TPS | 148 | 0% | 1,4 s |
| 300 TPS | 265 | 0% | 12 s |
| 450 TPS | 439 | 0% | 3,6 s |
| 600 TPS | 583 | 0% | 20 s |
| 800 TPS | 372 | 64% | 52 s |

### Onde aperta primeiro

| Gargalo | O sinal que vimos |
|:---|:---|
| Outbox, quando há muito alerta | Fila do Kafka zerada e alertas ainda pendentes no banco; a 800 TPS, 5.535 ao fim da rodada |
| Máquina | Segunda réplica piora o resultado e o macOS usa mais de 12 GB de disco como memória |
| PostgreSQL e Redis, no limite | Picos de CPU no banco acima de um processador e avisos de Redis sem resposta a 800 TPS |
| Partições | Não chegaram a limitar: são 12, para no máximo 12 consumidores |

### A conta para 8 mil e 25 mil TPS

**Tudo nesta tabela é extrapolação**, partindo de 500 TPS por instância (um pouco abaixo do que uma
réplica aceitou aqui com cerca de 1% de alertas) e 30% de folga.

| Peça | 8 mil TPS | 25 mil TPS |
|:---|:---|:---|
| Instâncias da aplicação, cerca de 2 vCPU e 1 GB cada | 21 | 65 |
| Partições de `transactions`, a 100 TPS por consumidor | pelo menos 130 | pelo menos 330 |
| Kafka | 3 brokers ou mais, replicação 3 | 6 brokers ou mais |
| Redis, cerca de 4 comandos por transação | 32 mil por segundo, em cluster | 100 mil por segundo, em cluster |
| Memória do Redis só para deduplicar por 2 horas, a 150 bytes por chave | cerca de 9 GB | cerca de 27 GB, se o pico durasse 2 horas |
| PostgreSQL, com 1% de alertas | 80 alertas por segundo | 250 alertas por segundo, com o outbox revisto |

Antes de acreditar nesses números eu rodaria o teste em máquinas separadas: gerador de carga
fora, Kafka com várias partições e uma instância sozinha até saturar. A escala linear é uma
hipótese, não uma medição.

<br>

## Segurança e LGPD

Motor de fraude mexe com dado de gente. Aqui vai o que já está de pé, o que ficou só no papel e,
sem rodeio, o que falta.

### Subindo com HTTPS

```bash
./infra/tls/gerar-certificado.sh
docker compose -f docker-compose.yml -f docker-compose.tls.yml --profile demo up -d --build
curl --cacert infra/tls/certs/server.crt https://localhost:8443/actuator/health/readiness
```

O certificado é autoassinado, vale 30 dias, é gerado na sua máquina e não vai para o Git. Nesse
modo a porta 8080 sai de cena, só TLS 1.2 e 1.3 entram e o `/actuator` fica fechado, tirando o
health de prontidão.

### O que já funciona

| Cuidado | Como está |
|:---|:---|
| Quem chama a API | API key por cliente, comparada em tempo constante |
| Excesso de chamadas | Limite por cliente no Redis; se o Redis cair, a API libera, para não parar o negócio |
| CPF ou cartão como identificador | `customerId` e `deviceId` com cara de CPF ou cartão são recusados: 400 na API e DLQ no consumo |
| Logs e DLQ | CPF, cartão e e-mail saem mascarados |
| Só o necessário | O alerta leva identificadores, regras, nota e severidade; a localização não vai para o banco |
| Segredos | Chaves e senha do banco vêm de variáveis de ambiente, com modelo em `.env.example`; o perfil `prod` não tem chave padrão |
| Portas da infraestrutura | Kafka, Redis, PostgreSQL e Grafana só atendem em `127.0.0.1` |

### Quanto tempo cada dado fica

| Onde | Prazo |
|:---|:---|
| Redis: deduplicação, janela de velocidade e perfil | 2 horas, 1 hora e 30 dias |
| Kafka: `transactions` | 24 horas |
| Kafka: `fraud-alerts` e DLQs | 7 dias |
| PostgreSQL: envios do outbox já entregues | 7 dias |
| PostgreSQL: alertas | 5 anos, ajustável em `fraude.retention` |

Uma limpeza roda de hora em hora no banco e nunca apaga alerta com envio pendente. Os 5 anos são
uma escolha de partida, e quem bate o martelo é o jurídico. Os prazos do Kafka valem para tópicos
criados do zero.

### LGPD em poucas linhas

| Ponto | Leitura deste projeto |
|:---|:---|
| Titular | O cliente que fez a transação |
| Controlador | O banco, que decide para que os dados servem |
| Operador | Quem processa em nome dele, como o provedor de nuvem |
| Encarregado | O canal do banco com o titular e com a ANPD |
| Base legal | Cumprimento de obrigação legal ou regulatória (art. 7º, II) e legítimo interesse na prevenção à fraude (art. 7º, IX), com teste de balanceamento |
| Dado sensível | O motor não usa. Se entrar biometria, o caminho é o art. 11, II, "g" |
| Decisão automatizada | O motor só alerta, quem decide é uma pessoa. Se um dia ele bloquear sozinho, o art. 20 dá ao titular o direito de pedir revisão |

Isso é uma leitura de engenharia, não um parecer jurídico.

### Limitações assumidas

- Kafka, Redis e PostgreSQL conversam sem TLS dentro da rede do Docker, e o Redis não tem senha. Em produção: TLS ou mTLS e autenticação em todos.
- Nada é criptografado em repouso. O caminho é disco cifrado com chave em um KMS; `customerId` segue legível, e um HMAC com chave fora do banco seria o próximo passo.
- A máscara reconhece padrões: pega CPF, cartão e e-mail, não pega nome nem endereço.
- Um CPF enviado por engano na API é recusado antes do Kafka; quem publica direto no tópico deixa o dado lá por até 24 horas.
- API key estática, sem rotação. Em produção: OAuth2 ou mTLS e um cofre de segredos.
- Não há tela ou API para o titular pedir acesso, correção ou exclusão, nem trilha de quem consultou o quê, nem relatório de impacto.

<br>

## Estrutura do repositório

```text
domain/                módulo do domínio (Java puro, sem Spring)
app/                   módulo da aplicação (adaptadores, configuração, Flyway)
infra/kafka/           script de criação dos tópicos
infra/grafana/         painel do motor, carregado junto com o Grafana
infra/nginx/           configuração do balanceador, com e sem TLS
infra/tls/             script do certificado autoassinado
infra/k6/              script de carga
docs/                  imagens deste README e JSON Schemas dos eventos
docker-compose.yml     infraestrutura local e réplicas
docker-compose.tls.yml balanceador com HTTPS
.github/CODEOWNERS     revisão do domínio
```

<br>

## Limitações

- Kafka, Redis, PostgreSQL e nginx rodam em instância única; só a aplicação tem réplicas.
- TLS só na borda e sem criptografia em repouso; ver [segurança e LGPD](#segurança-e-lgpd).
- A autenticação é por API key estática, sem rotação.
- Push e e-mail são simulados.
- Não há API para administrar regras, e uma versão publicada no tópico não é gravada no banco.
- Logs não são enviados ao Grafana; só métricas e traces.
- Pesos e limiares foram avaliados só com dados sintéticos.
- As regras somam pesos sem modelar correlação, e não há conversão de moeda.
- Os 8 mil e 25 mil TPS do enunciado não foram medidos; ver [a conta](#vazão-o-medido-e-a-conta).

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
