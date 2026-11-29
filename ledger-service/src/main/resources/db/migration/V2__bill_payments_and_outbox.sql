-- Phase 4: bill payments (docs/billpay-design.md). Additive only: existing rows remain valid.

-- New transaction type and the bill-pay states.
ALTER TABLE transactions DROP CONSTRAINT transactions_type_check;
ALTER TABLE transactions ADD CONSTRAINT transactions_type_check
    CHECK (type IN ('FLOAT_TOPUP', 'CASH_IN', 'CASH_OUT', 'BILL_PAY'));

ALTER TABLE transactions DROP CONSTRAINT transactions_state_check;
ALTER TABLE transactions ADD CONSTRAINT transactions_state_check
    CHECK (state IN ('INITIATED', 'AWAITING_OTP', 'FUNDS_BLOCKED', 'SENT_TO_BILLER', 'UNKNOWN',
                     'COMPLETED', 'FAILED', 'REVERSED'));

ALTER TABLE transactions
    ADD COLUMN biller_code VARCHAR(32),
    ADD COLUMN biller_type VARCHAR(16) CHECK (biller_type IN ('ELECTRICITY', 'DTH', 'RECHARGE')),
    ADD COLUMN account_ref VARCHAR(32);

ALTER TABLE transactions ADD CONSTRAINT bill_pay_has_biller_details
    CHECK (type <> 'BILL_PAY' OR (biller_code IS NOT NULL AND biller_type IS NOT NULL AND account_ref IS NOT NULL));

-- Transactional outbox: messages written in the SAME transaction as the money movement, published by OutboxRelay.
CREATE TABLE outbox (
    id           UUID        PRIMARY KEY,
    aggregate_id UUID        NOT NULL,              -- the transaction this message is about
    destination  VARCHAR(64) NOT NULL,              -- JMS queue (Phase 5: SNS topics too)
    type_id      VARCHAR(64) NOT NULL,              -- logical message type, sent as the "_type" property
    payload      TEXT        NOT NULL,              -- JSON
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    published_at TIMESTAMPTZ                        -- null = not yet published
);

CREATE INDEX idx_outbox_unpublished ON outbox (created_at) WHERE published_at IS NULL;
