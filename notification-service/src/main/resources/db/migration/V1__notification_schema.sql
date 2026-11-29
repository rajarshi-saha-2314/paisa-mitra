-- notification-service schema (notification_db)

-- Every message we sent. UNIQUE (event_id, channel) makes the SQS consumers idempotent: SQS delivers at least
-- once, and a redelivered event must not produce a second SMS.
CREATE TABLE sent_notifications (
    id            UUID         PRIMARY KEY,
    event_id      UUID         NOT NULL,
    channel       VARCHAR(8)   NOT NULL CHECK (channel IN ('SMS', 'PUSH')),
    recipient     VARCHAR(64)  NOT NULL,       -- phone (SMS) or agent id (push)
    language      VARCHAR(2)   NOT NULL CHECK (language IN ('EN', 'HI')),
    body          VARCHAR(500) NOT NULL,
    txn_reference VARCHAR(32),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT one_notification_per_event_and_channel UNIQUE (event_id, channel)
);

CREATE INDEX idx_sent_notifications_recipient ON sent_notifications (recipient, created_at DESC);

-- Audit trail of every transaction event, append-only (trigger), for disputes and compliance.
CREATE TABLE audit_log (
    id          UUID        PRIMARY KEY,
    event_id    UUID        NOT NULL UNIQUE,
    event_type  VARCHAR(32) NOT NULL,
    txn_id      UUID,
    payload     TEXT        NOT NULL,   -- the event exactly as received
    received_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE FUNCTION reject_audit_change() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'audit_log is append-only (% not allowed)', TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER audit_log_append_only BEFORE UPDATE OR DELETE ON audit_log
    FOR EACH ROW EXECUTE FUNCTION reject_audit_change();

-- Operational alerts for the ops dashboard (Phase 7).
CREATE TABLE ops_alerts (
    id              UUID        PRIMARY KEY,
    event_id        UUID        NOT NULL UNIQUE,
    alert_type      VARCHAR(32) NOT NULL CHECK (alert_type IN ('LOW_FLOAT')),
    agent_id        UUID        NOT NULL,
    balance_paise   BIGINT      NOT NULL,
    threshold_paise BIGINT      NOT NULL,
    txn_id          UUID,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_ops_alerts_created ON ops_alerts (created_at DESC);
