-- Regras versionadas, alertas e outbox.
-- O Postgres guarda o que precisa de consistência forte e transação ACID:
-- o alerta e o registro de outbox são gravados juntos (Transactional Outbox).

-- Regras: cada alteração cria uma nova versão; nunca se sobrescreve uma versão antiga.
-- Isso dá a trilha de auditoria (quem mudou o quê e quando) e permite explicar
-- qualquer alerta antigo pela versão exata da regra que disparou.
CREATE TABLE rule_version (
    rule_id     VARCHAR(100) NOT NULL,
    version     INTEGER      NOT NULL,
    name        VARCHAR(200) NOT NULL,
    mode        VARCHAR(20)  NOT NULL CHECK (mode IN ('ACTIVE', 'SHADOW', 'DISABLED')),
    weight      NUMERIC(4,3) NOT NULL CHECK (weight > 0 AND weight <= 1),
    condition   JSONB        NOT NULL,
    created_by  VARCHAR(100) NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    PRIMARY KEY (rule_id, version)
);

-- Alertas. alert_id é determinístico (UUID v5 de transactionId + regras e versões).
-- UNIQUE em transaction_id: no máximo um alerta por transação, mesmo que o evento
-- seja reprocessado com outra versão de regra. É a última camada de idempotência.
CREATE TABLE alert (
    alert_id               UUID         PRIMARY KEY,
    transaction_id         UUID         NOT NULL UNIQUE,
    customer_id            VARCHAR(100) NOT NULL,
    score                  NUMERIC(4,3) NOT NULL,
    severity               VARCHAR(10)  NOT NULL,
    partial                BOOLEAN      NOT NULL DEFAULT FALSE,
    rule_hits              JSONB        NOT NULL,
    transaction_timestamp  TIMESTAMPTZ  NOT NULL,
    created_at             TIMESTAMPTZ  NOT NULL
);

CREATE INDEX idx_alert_customer ON alert (customer_id, created_at DESC);

-- Outbox: uma linha por alerta e por canal (interno Kafka, push, e-mail).
-- O despachante lê as linhas PENDING com FOR UPDATE SKIP LOCKED, envia e marca SENT.
-- Falha agenda nova tentativa (next_attempt_at, com backoff e jitter); esgotadas as
-- tentativas, a linha vira DEAD e a mensagem vai para a DLQ.
CREATE TABLE outbox (
    id               BIGSERIAL    PRIMARY KEY,
    alert_id         UUID         NOT NULL REFERENCES alert (alert_id),
    channel          VARCHAR(20)  NOT NULL,
    payload          JSONB        NOT NULL,
    status           VARCHAR(10)  NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'SENT', 'DEAD')),
    attempts         INTEGER      NOT NULL DEFAULT 0,
    next_attempt_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    last_error       VARCHAR(500),
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    sent_at          TIMESTAMPTZ,
    UNIQUE (alert_id, channel)
);

-- Índice parcial: o despachante só consulta pendentes, que são poucas.
CREATE INDEX idx_outbox_pending ON outbox (next_attempt_at) WHERE status = 'PENDING';
