package com.paisamitra.notification.store;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Plain JDBC on purpose: these are append-mostly tables, and INSERT ... ON CONFLICT DO NOTHING is the clearest way
 * to say "record this event once; tell me if it was new". That one statement IS the idempotency check.
 */
@Repository
public class NotificationStore {

    private final JdbcTemplate jdbc;

    public NotificationStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** @return true if this (event, channel) is new and we now own sending it; false = duplicate delivery */
    @Transactional
    public boolean claim(UUID eventId, String channel, String recipient, String language, String body,
                         String txnReference, Instant now) {
        return jdbc.update("""
                insert into sent_notifications (id, event_id, channel, recipient, language, body, txn_reference, created_at)
                values (?, ?, ?, ?, ?, ?, ?, ?) on conflict (event_id, channel) do nothing""",
                UUID.randomUUID(), eventId, channel, recipient, language, body, txnReference, Timestamp.from(now)) == 1;
    }

    /** Sending failed after claiming: release the claim so the SQS redelivery can try again. */
    @Transactional
    public void release(UUID eventId, String channel) {
        jdbc.update("delete from sent_notifications where event_id = ? and channel = ?", eventId, channel);
    }

    @Transactional
    public boolean audit(UUID eventId, String eventType, UUID txnId, String payload, Instant now) {
        return jdbc.update("""
                insert into audit_log (id, event_id, event_type, txn_id, payload, received_at)
                values (?, ?, ?, ?, ?, ?) on conflict (event_id) do nothing""",
                UUID.randomUUID(), eventId, eventType, txnId, payload, Timestamp.from(now)) == 1;
    }

    @Transactional
    public boolean lowFloatAlert(UUID eventId, UUID agentId, long balance, long threshold, UUID txnId, Instant now) {
        return jdbc.update("""
                insert into ops_alerts (id, event_id, alert_type, agent_id, balance_paise, threshold_paise, txn_id, created_at)
                values (?, ?, 'LOW_FLOAT', ?, ?, ?, ?, ?) on conflict (event_id) do nothing""",
                UUID.randomUUID(), eventId, agentId, balance, threshold, txnId, Timestamp.from(now)) == 1;
    }

    public List<Map<String, Object>> recentNotifications(String recipient, String channel, int limit) {
        return jdbc.queryForList("""
                select event_id, channel, recipient, language, body, txn_reference, created_at from sent_notifications
                where (cast(? as varchar) is null or recipient = ?) and (cast(? as varchar) is null or channel = ?)
                order by created_at desc limit ?""", recipient, recipient, channel, channel, limit);
    }

    public List<Map<String, Object>> recentAlerts(int limit) {
        return jdbc.queryForList("""
                select event_id, alert_type, agent_id, balance_paise, threshold_paise, txn_id, created_at
                from ops_alerts order by created_at desc limit ?""", limit);
    }
}
