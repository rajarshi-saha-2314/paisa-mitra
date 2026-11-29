package com.paisamitra.common.events;

import java.time.Instant;
import java.util.UUID;

/**
 * biller-service → ledger-service on JMS queue {@value JmsQueues#BILLER_RESULT}: what happened.
 * May arrive more than once and (UNKNOWN then SUCCESS/FAILED) in sequence; the ledger applies it idempotently.
 */
public record BillerResultMessage(
        UUID txnId,
        String reference,
        Status status,
        String billerTxnId,
        String failureReason,
        Instant occurredAt) {

    public enum Status {
        /** Biller confirmed payment. */
        SUCCESS,
        /** Biller definitely did not take the money. */
        FAILED,
        /** We can't tell yet (e.g. timeout after sending); the reconciliation poller will find out. */
        UNKNOWN
    }
}
