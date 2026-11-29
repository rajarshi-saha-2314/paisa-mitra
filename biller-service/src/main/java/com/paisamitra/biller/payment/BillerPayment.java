package com.paisamitra.biller.payment;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

/** Our record of one "please pay" request, keyed by the ledger transaction id (txn_id is UNIQUE). */
@Entity
@Table(name = "biller_payments")
public class BillerPayment {

    @Id
    private UUID id;

    @Column(name = "txn_id", nullable = false, unique = true, updatable = false)
    private UUID txnId;

    @Column(nullable = false, unique = true, updatable = false)
    private String reference;

    @Column(name = "biller_code", nullable = false, updatable = false)
    private String billerCode;

    @Column(name = "account_ref", nullable = false, updatable = false)
    private String accountRef;

    @Column(name = "amount_paise", nullable = false, updatable = false)
    private long amountPaise;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentStatus status;

    @Column(name = "biller_txn_id")
    private String billerTxnId;

    @Column(name = "failure_reason")
    private String failureReason;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "poll_count", nullable = false)
    private int pollCount;

    @Column(name = "next_poll_at")
    private Instant nextPollAt;

    @Column(nullable = false)
    private boolean stuck;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private Long version;

    protected BillerPayment() {
    }

    public UUID getId() {
        return id;
    }

    public UUID getTxnId() {
        return txnId;
    }

    public String getReference() {
        return reference;
    }

    public String getBillerCode() {
        return billerCode;
    }

    public String getAccountRef() {
        return accountRef;
    }

    public long getAmountPaise() {
        return amountPaise;
    }

    public PaymentStatus getStatus() {
        return status;
    }

    public String getBillerTxnId() {
        return billerTxnId;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public int getAttempts() {
        return attempts;
    }

    public int getPollCount() {
        return pollCount;
    }

    public Instant getNextPollAt() {
        return nextPollAt;
    }

    public boolean isStuck() {
        return stuck;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    // ---- state changes (called by PaymentStore inside transactions) ----

    void startAttempt(Instant now) {
        status = PaymentStatus.PROCESSING;
        attempts++;
        updatedAt = now;
    }

    void retryPending(String reason, Instant now) {
        status = PaymentStatus.RETRY_PENDING;
        failureReason = trim(reason);
        updatedAt = now;
    }

    void succeed(String billerTxnId, Instant now) {
        status = PaymentStatus.SUCCESS;
        this.billerTxnId = billerTxnId;
        failureReason = null;
        stuck = false;
        nextPollAt = null;
        updatedAt = now;
    }

    void fail(String reason, Instant now) {
        status = PaymentStatus.FAILED;
        failureReason = trim(reason);
        stuck = false;
        nextPollAt = null;
        updatedAt = now;
    }

    void unknown(String reason, Instant nextPoll, boolean stuck, Instant now) {
        status = PaymentStatus.UNKNOWN;
        failureReason = trim(reason);
        nextPollAt = nextPoll;
        this.stuck = this.stuck || stuck;
        updatedAt = now;
    }

    void reschedule(Instant nextPoll, boolean stuck, Instant now) {
        pollCount++;
        nextPollAt = nextPoll;
        this.stuck = this.stuck || stuck;
        updatedAt = now;
    }

    private static String trim(String s) {
        return s == null || s.length() <= 200 ? s : s.substring(0, 200);
    }
}
