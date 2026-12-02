#!/usr/bin/env bash
# Cria os tópicos do motor de detecção. Idempotente (--if-not-exists): pode rodar
# quantas vezes quiser. Executado pelo serviço kafka-init do docker-compose.
set -euo pipefail

BOOTSTRAP="${BOOTSTRAP_SERVERS:-kafka:29092}"
KT=/opt/kafka/bin/kafka-topics.sh

# Localmente usamos 12 partições. Em produção seriam 48: a partição limita o
# paralelismo máximo de consumo (uma partição por consumidor do grupo), e 48 dá
# margem para escalar horizontalmente sem precisar reparticionar (o que quebraria
# a ordenação por chave customerId).
TRANSACTIONS_PARTITIONS="${TRANSACTIONS_PARTITIONS:-12}"

create() {
  local name="$1"; shift
  echo ">> criando tópico ${name}"
  "$KT" --bootstrap-server "$BOOTSTRAP" --create --if-not-exists \
    --topic "$name" --replication-factor 1 "$@"
}

# Eventos de transação, particionados por customerId.
create transactions --partitions "$TRANSACTIONS_PARTITIONS"

# Regras: tópico compactado, guarda só a última versão de cada regra (chave = ruleId).
# Uma partição: o volume é pequeno e todas as instâncias leem o tópico inteiro.
create rules --partitions 1 --config cleanup.policy=compact

# Alertas gerados pelo motor (mesmo particionamento das transações).
create fraud-alerts --partitions "$TRANSACTIONS_PARTITIONS"

# Dead letter queue: mensagens que falharam após as tentativas de reprocessamento.
create fraud-alerts-dlq --partitions 1

# DLQ da entrada: eventos de transação inválidos (JSON quebrado, campo faltando).
# Separada da fraud-alerts-dlq porque o dono e o reprocessamento são diferentes:
# aqui o problema é do produtor; lá, de um canal de notificação.
create transactions-dlq --partitions 1

echo ">> tópicos existentes:"
"$KT" --bootstrap-server "$BOOTSTRAP" --list
