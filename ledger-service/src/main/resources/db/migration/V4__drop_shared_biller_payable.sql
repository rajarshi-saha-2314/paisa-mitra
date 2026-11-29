-- Phase 9: V1 seeded a shared BILLER_PAYABLE system account, but since Phase 4 every biller has its own payable
-- (owner = a UUID derived from the biller code), so settlement pays each biller exactly what we owe it.
-- The shared one never received an entry. Remove it -- only if it is still empty -- and forbid it from returning.
DELETE FROM accounts a
WHERE a.id = '00000000-0000-0000-0000-0000000000b3'
  AND a.account_type = 'BILLER_PAYABLE'
  AND a.balance_paise = 0
  AND NOT EXISTS (SELECT 1 FROM journal_entries e WHERE e.account_id = a.id);

-- Fails loudly (aborting the migration) if the shared account somehow had entries: that would need a human.
ALTER TABLE accounts ADD CONSTRAINT biller_payable_is_per_biller
    CHECK (account_type <> 'BILLER_PAYABLE' OR owner_id <> '00000000-0000-0000-0000-000000000000');
