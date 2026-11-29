-- identity-service schema (identity_db).
-- Credentials live in ONE table (user_accounts) so login, lockout and JWT issuing have a single code path;
-- role-specific data lives in profile tables keyed by the same id.

CREATE TABLE user_accounts (
    id                 UUID         PRIMARY KEY,
    login_id           VARCHAR(64)  NOT NULL UNIQUE,      -- phone (+91XXXXXXXXXX) for agents/customers, username for staff
    -- BCrypt hash: the password for AGENT/OPS/ADMIN, the MPIN for CUSTOMER.
    -- NULL only for a customer who hasn't set their MPIN yet (they set it themselves via OTP).
    password_hash      VARCHAR(100),
    role               VARCHAR(16)  NOT NULL CHECK (role IN ('AGENT', 'CUSTOMER', 'OPS', 'ADMIN')),
    full_name          VARCHAR(120) NOT NULL,
    phone              VARCHAR(13)  CHECK (phone ~ '^\+91[6-9][0-9]{9}$'),  -- Indian mobile, E.164; null allowed for staff
    status             VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'SUSPENDED')),
    failed_login_count INT          NOT NULL DEFAULT 0 CHECK (failed_login_count >= 0),  -- consecutive failures
    locked_until       TIMESTAMPTZ,                       -- null = not locked
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    version            BIGINT       NOT NULL DEFAULT 0,   -- JPA @Version (optimistic locking)
    CONSTRAINT password_required_except_new_customers
        CHECK (password_hash IS NOT NULL OR role = 'CUSTOMER')
);

CREATE INDEX idx_user_accounts_role ON user_accounts (role);

-- Human-friendly agent codes: AG000001, AG000002, ...
CREATE SEQUENCE agent_code_seq START WITH 1 INCREMENT BY 1;

CREATE TABLE agent_profiles (
    user_id    UUID         PRIMARY KEY REFERENCES user_accounts (id),
    agent_code VARCHAR(12)  NOT NULL UNIQUE,
    shop_name  VARCHAR(120) NOT NULL,
    pincode    CHAR(6)      NOT NULL CHECK (pincode ~ '^[1-9][0-9]{5}$'),
    district   VARCHAR(80)  NOT NULL,
    state      VARCHAR(80)  NOT NULL
);

CREATE TABLE customer_profiles (
    user_id            UUID        PRIMARY KEY REFERENCES user_accounts (id),
    kyc_tier           VARCHAR(16) NOT NULL DEFAULT 'MIN_KYC' CHECK (kyc_tier IN ('MIN_KYC', 'FULL_KYC')),
    -- Aadhaar: we store ONLY the last 4 digits (masked display) and the biometric provider's reference ID.
    -- The full number is never stored, not even hashed: CHAR(4) makes it physically impossible.
    aadhaar_last4      CHAR(4)     CHECK (aadhaar_last4 ~ '^[0-9]{4}$'),
    biometric_ref_id   VARCHAR(64),
    kyc_verified_at    TIMESTAMPTZ,
    mpin_status        VARCHAR(16) NOT NULL DEFAULT 'NOT_SET' CHECK (mpin_status IN ('NOT_SET', 'ACTIVE', 'BLOCKED')),
    mpin_set_at        TIMESTAMPTZ,
    onboarded_by_agent UUID        NOT NULL REFERENCES agent_profiles (user_id),
    -- FULL_KYC must carry its proof (masked Aadhaar + biometric reference); MIN_KYC must not carry any.
    CONSTRAINT kyc_proof_matches_tier CHECK (
        (kyc_tier = 'FULL_KYC' AND aadhaar_last4 IS NOT NULL AND biometric_ref_id IS NOT NULL AND kyc_verified_at IS NOT NULL)
        OR
        (kyc_tier = 'MIN_KYC'  AND aadhaar_last4 IS NULL AND biometric_ref_id IS NULL)
    ),
    CONSTRAINT mpin_set_at_matches_status CHECK (mpin_status = 'NOT_SET' OR mpin_set_at IS NOT NULL)
);

CREATE INDEX idx_customer_profiles_agent ON customer_profiles (onboarded_by_agent);

-- Audit trail of KYC tier changes. Append-only: rows can be inserted, never changed or deleted.
CREATE TABLE kyc_events (
    id                UUID        PRIMARY KEY,
    customer_id       UUID        NOT NULL REFERENCES customer_profiles (user_id),
    from_tier         VARCHAR(16) CHECK (from_tier IN ('MIN_KYC', 'FULL_KYC')),          -- null at onboarding
    to_tier           VARCHAR(16) NOT NULL CHECK (to_tier IN ('MIN_KYC', 'FULL_KYC')),
    method            VARCHAR(16) NOT NULL CHECK (method IN ('ONBOARDING', 'BIOMETRIC')),
    verified_by_agent UUID        NOT NULL REFERENCES agent_profiles (user_id),
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_kyc_events_customer ON kyc_events (customer_id, created_at);

-- Enforce append-only at the database level, so even a buggy service (or a manual UPDATE) can't rewrite history.
CREATE FUNCTION reject_kyc_event_change() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'kyc_events is append-only (% not allowed)', TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER kyc_events_append_only
    BEFORE UPDATE OR DELETE ON kyc_events
    FOR EACH ROW EXECUTE FUNCTION reject_kyc_event_change();
