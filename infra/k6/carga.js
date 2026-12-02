// Teste de carga da ingestão REST.
//
// Uso (com a aplicação rodando em localhost:8080):
//   k6 run infra/k6/carga.js
//   k6 run -e TPS=2000 -e DURACAO=2m infra/k6/carga.js
//   docker run --rm -i --network host grafana/k6:1.8.3 run -e BASE_URL=http://localhost:8080 - < infra/k6/carga.js
//
// O que mede: vazão sustentada e latência p95/p99 da API (até o 202 Accepted).
// A latência ponta a ponta até o alerta (SLO de 500 ms) é medida pela própria aplicação,
// na métrica fraud_detection_latency (ver Grafana), porque o processamento é assíncrono.
//
// Honestidade sobre o número: um notebook mede a vazão de UMA instância. Os 25k TPS
// do enunciado são demonstrados por extrapolação horizontal (instâncias x partições).

import http from 'k6/http';
import { check } from 'k6';
import { uuidv4 } from 'https://jslib.k6.io/k6-utils/1.4.0/index.js';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const TPS = parseInt(__ENV.TPS || '500');
const DURACAO = __ENV.DURACAO || '1m';
const CLIENTES = parseInt(__ENV.CLIENTES || '10000');

export const options = {
  scenarios: {
    taxa_constante: {
      executor: 'constant-arrival-rate',
      rate: TPS,
      timeUnit: '1s',
      duration: DURACAO,
      preAllocatedVUs: Math.max(50, Math.ceil(TPS / 10)),
      maxVUs: Math.max(200, TPS),
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    'http_req_duration{expected_response:true}': ['p(95)<100', 'p(99)<250'],
  },
};

const CANAIS = ['CARD_PRESENT', 'ECOMMERCE', 'MOBILE', 'PIX'];

function valorAleatorio() {
  // Maioria de valores baixos; 1% acima de R$ 10.000 para exercitar a regra de valor alto.
  const r = Math.random();
  const v = r < 0.01 ? 10000 + Math.random() * 20000 : 5 + Math.random() * 800;
  return v.toFixed(2);
}

export default function () {
  const cliente = `cliente-${Math.floor(Math.random() * CLIENTES)}`;
  const corpo = {
    transactionId: uuidv4(),
    customerId: cliente,
    amount: valorAleatorio(),
    currency: 'BRL',
    merchantId: `merchant-${Math.floor(Math.random() * 500)}`,
    merchantCategory: '5411',
    channel: CANAIS[Math.floor(Math.random() * CANAIS.length)],
    deviceId: `device-${cliente}`,
    timestamp: new Date().toISOString(),
  };

  const res = http.post(`${BASE_URL}/api/v1/transactions`, JSON.stringify(corpo), {
    headers: { 'Content-Type': 'application/json', 'X-Client-Id': 'k6' },
  });
  check(res, { 'status 202': (r) => r.status === 202 });
}
