-- settlement-service tables (settlement_db)

-- The ledger's view of a (biller, business day), loaded at the start of each recon run.
CREATE TABLE recon_ledger_snapshot (
    biller_code   VARCHAR(32) NOT NULL,
    business_date DATE        NOT NULL,
    reference     VARCHAR(40) NOT NULL,
    account_ref   VARCHAR(32),
    amount_paise  BIGINT      NOT NULL,
    matched       BOOLEAN     NOT NULL DEFAULT FALSE,   -- set when the biller's file contains this reference
    PRIMARY KEY (biller_code, business_date, reference)
);

-- Outcome for every reference seen on either side.
CREATE TABLE recon_items (
    id                 UUID        PRIMARY KEY,
    biller_code        VARCHAR(32) NOT NULL,
    business_date      DATE        NOT NULL,
    reference          VARCHAR(40) NOT NULL,
    biller_txn_id      VARCHAR(64),
    our_amount_paise   BIGINT,                         -- null = we have no such payment
    their_amount_paise BIGINT,                         -- null = the biller has no such payment
    result             VARCHAR(16) NOT NULL CHECK (result IN ('MATCHED', 'MISSING_OURS', 'MISSING_THEIRS', 'AMOUNT_MISMATCH')),
    created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT one_result_per_reference UNIQUE (biller_code, business_date, reference)
);

-- Ops work queue: every non-MATCHED item. Survives recon reruns, so a RESOLVED exception stays resolved.
CREATE TABLE recon_exceptions (
    id                 UUID         PRIMARY KEY,
    biller_code        VARCHAR(32)  NOT NULL,
    business_date      DATE         NOT NULL,
    reference          VARCHAR(40)  NOT NULL,
    type               VARCHAR(16)  NOT NULL CHECK (type IN ('MISSING_OURS', 'MISSING_THEIRS', 'AMOUNT_MISMATCH')),
    our_amount_paise   BIGINT,
    their_amount_paise BIGINT,
    status             VARCHAR(10)  NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'RESOLVED')),
    resolution_note    VARCHAR(500),
    resolved_by        UUID,
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    resolved_at        TIMESTAMPTZ,
    CONSTRAINT one_exception_per_reference UNIQUE (biller_code, business_date, reference)
);

CREATE INDEX idx_recon_exceptions_status ON recon_exceptions (status, business_date DESC);

-- What we paid each biller per day (ledger posting is also idempotent via external_ref).
CREATE TABLE settlements (
    id               UUID        PRIMARY KEY,
    biller_code      VARCHAR(32) NOT NULL,
    business_date    DATE        NOT NULL,
    amount_paise     BIGINT      NOT NULL CHECK (amount_paise > 0),
    matched_count    INT         NOT NULL,
    ledger_reference VARCHAR(32) NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT one_settlement_per_biller_day UNIQUE (biller_code, business_date)
);

CREATE TABLE commission_payouts (
    id               UUID        PRIMARY KEY,
    agent_id         UUID        NOT NULL,
    period           CHAR(7)     NOT NULL,              -- yyyy-MM
    amount_paise     BIGINT      NOT NULL CHECK (amount_paise > 0),
    ledger_reference VARCHAR(32) NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT one_payout_per_agent_period UNIQUE (agent_id, period)
);
