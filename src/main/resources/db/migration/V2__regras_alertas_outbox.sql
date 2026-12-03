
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

CREATE INDEX idx_outbox_pending ON outbox (next_attempt_at) WHERE status = 'PENDING';
