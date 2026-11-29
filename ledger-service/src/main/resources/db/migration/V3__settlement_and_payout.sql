-- Phase 6: biller settlement and agent commission payout (docs: phase 6 decisions). Additive for existing rows.

ALTER TABLE transactions DROP CONSTRAINT transactions_type_check;
ALTER TABLE transactions ALTER COLUMN type TYPE VARCHAR(24);   -- 'COMMISSION_PAYOUT' is 17 characters
ALTER TABLE transactions ADD CONSTRAINT transactions_type_check
    CHECK (type IN ('FLOAT_TOPUP', 'CASH_IN', 'CASH_OUT', 'BILL_PAY', 'SETTLEMENT', 'COMMISSION_PAYOUT'));

-- A settlement pays a biller from the platform's bank: no agent is involved. Every other type keeps requiring one.
ALTER TABLE transactions ALTER COLUMN agent_id DROP NOT NULL;
ALTER TABLE transactions ADD CONSTRAINT agent_required_except_settlement
    CHECK (type = 'SETTLEMENT' OR agent_id IS NOT NULL);

-- Business key for batch-driven postings (SETTLE-<biller>-<date>, PAYOUT-<agent>-<yyyy-MM>).
-- UNIQUE = a rerun of the same batch job can never post the same settlement or payout twice.
ALTER TABLE transactions ADD COLUMN external_ref VARCHAR(80) UNIQUE;
