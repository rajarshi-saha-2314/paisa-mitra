package com.paisamitra.ledger.txn;

import com.paisamitra.common.events.BillerType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

/** A business transaction (cash-in, cash-out, top-up). State changes go ONLY through {@link TxnStateMachine}. */
@Entity
@Table(name = "transactions")
public class Transaction {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true, updatable = false)
    private String reference;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private TxnType type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TxnState state;

    /** Null only for SETTLEMENT (platform pays a biller; no agent involved). */
    @Column(name = "agent_id", updatable = false)
    private UUID agentId;

    @Column(name = "customer_id", updatable = false)
    private UUID customerId;

    @Column(name = "amount_paise", nullable = false, updatable = false)
    private long amountPaise;

    @Column(name = "initiated_by", nullable = false, updatable = false)
    private UUID initiatedBy;

    /** Bill pay only (null otherwise). */
    @Column(name = "biller_code", updatable = false)
    private String billerCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "biller_type", updatable = false)
    private BillerType billerType;

    @Column(name = "account_ref", updatable = false)
    private String accountRef;

    /** Business key of batch postings (SETTLE-..., PAYOUT-...); UNIQUE in the DB so reruns can't double-post. */
    @Column(name = "external_ref", unique = true, updatable = false)
    private String externalRef;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private Long version;

    protected Transaction() {
    }

    Transaction(String reference, TxnType type, UUID agentId, UUID customerId, long amountPaise, UUID initiatedBy,
                Instant now) {
        this.id = UUID.randomUUID();
        this.reference = reference;
        this.type = type;
        this.state = TxnState.INITIATED;
        this.agentId = agentId;
        this.customerId = customerId;
        this.amountPaise = amountPaise;
        this.initiatedBy = initiatedBy;
        this.createdAt = now;
        this.updatedAt = now;
    }

    void setExternalRef(String externalRef) {
        this.externalRef = externalRef;
    }

    void setBillerDetails(String billerCode, BillerType billerType, String accountRef) {
        this.billerCode = billerCode;
        this.billerType = billerType;
        this.accountRef = accountRef;
    }

    /** Package-private: only the state machine may call this, after checking the transition is legal. */
    void moveTo(TxnState next, Instant now) {
        this.state = next;
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public String getReference() {
        return reference;
    }

    public TxnType getType() {
        return type;
    }

    public TxnState getState() {
        return state;
    }

    public UUID getAgentId() {
        return agentId;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public long getAmountPaise() {
        return amountPaise;
    }

    public UUID getInitiatedBy() {
        return initiatedBy;
    }

    public String getBillerCode() {
        return billerCode;
    }

    public BillerType getBillerType() {
        return billerType;
    }

    public String getAccountRef() {
        return accountRef;
    }

    public String getExternalRef() {
        return externalRef;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
