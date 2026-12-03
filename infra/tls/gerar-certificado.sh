#!/usr/bin/env bash
set -euo pipefail

DESTINO="$(cd "$(dirname "$0")" && pwd)/certs"
mkdir -p "$DESTINO"

openssl req -x509 -newkey rsa:2048 -nodes -days 30 \
  -keyout "$DESTINO/server.key" -out "$DESTINO/server.crt" \
  -subj "/CN=localhost" \
  -addext "subjectAltName=DNS:localhost,IP:127.0.0.1"

chmod 600 "$DESTINO/server.key"
echo "certificado autoassinado em $DESTINO, válido por 30 dias"
