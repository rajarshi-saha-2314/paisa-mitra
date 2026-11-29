-- Phase 5: customers choose the language of their SMS receipts. Additive; existing customers default to Hindi.
ALTER TABLE customer_profiles
    ADD COLUMN preferred_language VARCHAR(2) NOT NULL DEFAULT 'HI' CHECK (preferred_language IN ('EN', 'HI'));
