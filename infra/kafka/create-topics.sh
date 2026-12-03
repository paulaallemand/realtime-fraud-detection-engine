#!/usr/bin/env bash
set -euo pipefail

BOOTSTRAP="${BOOTSTRAP_SERVERS:-kafka:29092}"
KT=/opt/kafka/bin/kafka-topics.sh

TRANSACTIONS_PARTITIONS="${TRANSACTIONS_PARTITIONS:-12}"

create() {
  local name="$1"; shift
  echo ">> criando tópico ${name}"
  "$KT" --bootstrap-server "$BOOTSTRAP" --create --if-not-exists \
    --topic "$name" --replication-factor 1 "$@"
}

create transactions --partitions "$TRANSACTIONS_PARTITIONS"

create rules --partitions 1 --config cleanup.policy=compact

create fraud-alerts --partitions "$TRANSACTIONS_PARTITIONS"

create fraud-alerts-dlq --partitions 1

create transactions-dlq --partitions 1

echo ">> tópicos existentes:"
"$KT" --bootstrap-server "$BOOTSTRAP" --list
