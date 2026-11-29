-- ledger-service schema (ledger_db). See docs/ledger-design.md.
-- Money: BIGINT paise. Entries are SIGNED: debit = +, credit = -. Every journal sums to 0.

CREATE TABLE accounts (
    id             UUID        PRIMARY KEY,
    account_type   VARCHAR(32) NOT NULL CHECK (account_type IN ('AGENT_FLOAT', 'CUSTOMER_WALLET', 'BANK_SETTLEMENT',
                                       'BILLER_SUSPENSE', 'BILLER_PAYABLE', 'COMMISSION_EXPENSE', 'AGENT_COMMISSION_PAYABLE')),
    -- agent/customer id; system accounts use the all-zero UUID (keeps the UNIQUE simple: no NULLs)
    owner_id       UUID        NOT NULL,
    -- +1 = debit-normal (assets, expenses), -1 = credit-normal (liabilities). Displayed balance = balance_paise * normal_sign
    normal_sign    SMALLINT    NOT NULL CHECK (normal_sign IN (1, -1)),
    balance_paise  BIGINT      NOT NULL DEFAULT 0,      -- signed sum of this account's entries
    allow_negative BOOLEAN     NOT NULL,
    version        BIGINT      NOT NULL DEFAULT 0,      -- JPA @Version: optimistic locking against overdrafts
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT one_account_per_owner_and_type UNIQUE (account_type, owner_id),
    -- Last line of defence: even if application code had a bug, float/wallet can never go below zero.
    CONSTRAINT no_overdraft CHECK (allow_negative OR balance_paise * normal_sign >= 0)
);

-- System accounts (owner = all-zero UUID)
INSERT INTO accounts (id, account_type, owner_id, normal_sign, allow_negative) VALUES
    ('00000000-0000-0000-0000-0000000000b1', 'BANK_SETTLEMENT',    '00000000-0000-0000-0000-000000000000',  1, TRUE),
    ('00000000-0000-0000-0000-0000000000b2', 'BILLER_SUSPENSE',    '00000000-0000-0000-0000-000000000000', -1, FALSE),
    ('00000000-0000-0000-0000-0000000000b3', 'BILLER_PAYABLE',     '00000000-0000-0000-0000-000000000000', -1, FALSE),
    ('00000000-0000-0000-0000-0000000000b4', 'COMMISSION_EXPENSE', '00000000-0000-0000-0000-000000000000',  1, TRUE);

CREATE SEQUENCE txn_reference_seq START WITH 1 INCREMENT BY 1;

CREATE TABLE transactions (
    id           UUID        PRIMARY KEY,
    reference    VARCHAR(32) NOT NULL UNIQUE,            -- TXN-20261129-000123 (shown to agents/customers)
    type         VARCHAR(16) NOT NULL CHECK (type IN ('FLOAT_TOPUP', 'CASH_IN', 'CASH_OUT')),
    state        VARCHAR(16) NOT NULL CHECK (state IN ('INITIATED', 'AWAITING_OTP', 'COMPLETED', 'FAILED')),
    agent_id     UUID        NOT NULL,
    customer_id  UUID,
    amount_paise BIGINT      NOT NULL CHECK (amount_paise > 0),
    initiated_by UUID        NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    version      BIGINT      NOT NULL DEFAULT 0
);

CREATE INDEX idx_transactions_agent ON transactions (agent_id, created_at DESC);
CREATE INDEX idx_transactions_customer ON transactions (customer_id, created_at DESC);

CREATE TABLE txn_state_history (
    id         UUID        PRIMARY KEY,
    txn_id     UUID        NOT NULL REFERENCES transactions (id),
    from_state VARCHAR(16),
    to_state   VARCHAR(16) NOT NULL,
    reason     VARCHAR(200),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_txn_state_history_txn ON txn_state_history (txn_id, created_at);

CREATE TABLE journals (
    id          UUID         PRIMARY KEY,
    txn_id      UUID         NOT NULL REFERENCES transactions (id),
    description VARCHAR(200) NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE journal_entries (
    id           UUID        PRIMARY KEY,
    journal_id   UUID        NOT NULL REFERENCES journals (id),
    account_id   UUID        NOT NULL REFERENCES accounts (id),
    amount_paise BIGINT      NOT NULL CHECK (amount_paise <> 0),   -- signed: debit +, credit -
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_journal_entries_journal ON journal_entries (journal_id);
CREATE INDEX idx_journal_entries_account ON journal_entries (account_id);

-- ---- Database-level invariants ----

-- 1. Every journal balances. DEFERRED: checked at COMMIT, after all of a journal's entries are inserted
--    (row by row the sum is temporarily non-zero). An unbalanced journal makes the whole commit fail.
CREATE FUNCTION assert_journal_balanced() RETURNS trigger AS $$
DECLARE
    total BIGINT;
BEGIN
    SELECT COALESCE(SUM(amount_paise), 0) INTO total FROM journal_entries WHERE journal_id = NEW.journal_id;
    IF total <> 0 THEN
        RAISE EXCEPTION 'Journal % is unbalanced: entries sum to % paise', NEW.journal_id, total;
    END IF;
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

CREATE CONSTRAINT TRIGGER journal_must_balance
    AFTER INSERT ON journal_entries
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION assert_journal_balanced();

-- 2. The ledger is append-only: corrections are new reversing journals, never edits.
CREATE FUNCTION reject_ledger_change() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION '% is append-only (% not allowed)', TG_TABLE_NAME, TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER journals_append_only BEFORE UPDATE OR DELETE ON journals
    FOR EACH ROW EXECUTE FUNCTION reject_ledger_change();
CREATE TRIGGER journal_entries_append_only BEFORE UPDATE OR DELETE ON journal_entries
    FOR EACH ROW EXECUTE FUNCTION reject_ledger_change();
CREATE TRIGGER txn_state_history_append_only BEFORE UPDATE OR DELETE ON txn_state_history
    FOR EACH ROW EXECUTE FUNCTION reject_ledger_change();
