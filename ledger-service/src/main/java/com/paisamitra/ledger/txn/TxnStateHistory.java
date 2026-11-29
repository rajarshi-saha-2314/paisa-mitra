package com.paisamitra.ledger.txn;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.UUID;

/** Every state transition, persisted (append-only). */
@Entity
@Immutable
@Table(name = "txn_state_history")
public class TxnStateHistory implements Persistable<UUID> {

    @Id
    private UUID id;

    @Column(name = "txn_id", nullable = false)
    private UUID txnId;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_state")
    private TxnState fromState;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_state", nullable = false)
    private TxnState toState;

    private String reason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected TxnStateHistory() {
    }

    TxnStateHistory(UUID txnId, TxnState fromState, TxnState toState, String reason, Instant createdAt) {
        this.id = UUID.randomUUID();
        this.txnId = txnId;
        this.fromState = fromState;
        this.toState = toState;
        this.reason = reason == null || reason.length() <= 200 ? reason : reason.substring(0, 200);
        this.createdAt = createdAt;
    }

    @Override
    public UUID getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return true;
    }

    public TxnState getFromState() {
        return fromState;
    }

    public TxnState getToState() {
        return toState;
    }

    public String getReason() {
        return reason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
