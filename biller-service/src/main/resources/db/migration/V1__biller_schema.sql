-- biller-service schema (biller_db)

CREATE TABLE billers (
    code       VARCHAR(32)  PRIMARY KEY,
    name       VARCHAR(120) NOT NULL,
    type       VARCHAR(16)  NOT NULL CHECK (type IN ('ELECTRICITY', 'DTH', 'RECHARGE')),
    active     BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);

INSERT INTO billers (code, name, type) VALUES
    ('BSES_DELHI',  'BSES Rajdhani Power (Delhi)', 'ELECTRICITY'),
    ('TATA_PLAY',   'Tata Play DTH',               'DTH'),
    ('JIO_PREPAID', 'Jio Prepaid Recharge',        'RECHARGE');

-- One row per ledger transaction we were asked to pay. txn_id UNIQUE = idempotent consumer.
CREATE TABLE biller_payments (
    id             UUID         PRIMARY KEY,
    txn_id         UUID         NOT NULL UNIQUE,
    reference      VARCHAR(32)  NOT NULL UNIQUE,     -- sent to the biller as its idempotency key
    biller_code    VARCHAR(32)  NOT NULL REFERENCES billers (code),
    account_ref    VARCHAR(32)  NOT NULL,
    amount_paise   BIGINT       NOT NULL CHECK (amount_paise > 0),
    -- PROCESSING: biller call in flight | RETRY_PENDING: last attempt never reached the biller (safe to retry)
    -- SUCCESS / FAILED: final | UNKNOWN: outcome unclear, the reconciliation poller owns it
    status         VARCHAR(16)  NOT NULL CHECK (status IN ('PROCESSING', 'RETRY_PENDING', 'SUCCESS', 'FAILED', 'UNKNOWN')),
    biller_txn_id  VARCHAR(64),
    failure_reason VARCHAR(200),
    attempts       INT          NOT NULL DEFAULT 0,
    poll_count     INT          NOT NULL DEFAULT 0,
    next_poll_at   TIMESTAMPTZ,
    stuck          BOOLEAN      NOT NULL DEFAULT FALSE,   -- shown to ops (DLQ'd or unresolved for 24 h)
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    version        BIGINT       NOT NULL DEFAULT 0
);

-- The poller's work queue: only UNKNOWN rows, ordered by when they're due.
CREATE INDEX idx_biller_payments_due ON biller_payments (next_poll_at) WHERE status = 'UNKNOWN';
CREATE INDEX idx_biller_payments_status ON biller_payments (status, stuck);
