-- Cross-midnight payments (Phase 9). Our ledger dates a bill payment by INITIATION time; the biller dates it by
-- PAID time, which is the same day or later. A payment started at 23:59 and paid at 00:01 is therefore in our
-- day D and the biller's day D+1. Recon now looks one day across:
--   * biller file D has a reference our ledger has on D-1  -> MATCHED on D (paid in D's settlement), matched_on = D-1
--   * our ledger D has a reference the biller files on D+1 -> CARRIED_OVER on D (no exception, not paid on D),
--     matched_on = D+1; it is MATCHED (and paid) when D+1 is reconciled.
ALTER TABLE recon_items DROP CONSTRAINT recon_items_result_check;
ALTER TABLE recon_items ALTER COLUMN result TYPE VARCHAR(20);
ALTER TABLE recon_items ADD CONSTRAINT recon_items_result_check
    CHECK (result IN ('MATCHED', 'MISSING_OURS', 'MISSING_THEIRS', 'AMOUNT_MISMATCH', 'CARRIED_OVER'));

-- The other side's business date for a cross-day match (null = same day).
ALTER TABLE recon_items ADD COLUMN matched_on DATE;
