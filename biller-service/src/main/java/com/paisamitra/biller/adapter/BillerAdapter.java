package com.paisamitra.biller.adapter;

import com.paisamitra.common.events.BillerType;

/**
 * Adapter pattern: one uniform interface over billers that each speak a different HTTP dialect.
 * The rest of biller-service only ever sees {@link PayResult} and {@link StatusResult}.
 */
public interface BillerAdapter {

    BillerType type();

    /**
     * @return Paid / Rejected / Unknown
     * @throws BillerUnreachableException the request provably never reached the biller (safe to retry)
     */
    PayResult pay(PaymentRequest request);

    /** Asks the biller what happened to an earlier payment (used by the reconciliation poller). */
    StatusResult status(String reference);

    /** @param reference our transaction reference: the biller's idempotency key */
    record PaymentRequest(String reference, String accountRef, long amountPaise) {
    }

    sealed interface PayResult permits Paid, Rejected, Unknown {
    }

    record Paid(String billerTxnId) implements PayResult {
    }

    /** Definitive: the biller did NOT take the money. */
    record Rejected(String reason) implements PayResult {
    }

    /** Ambiguous: the request was sent but we don't know the outcome. Never retry the payment itself. */
    record Unknown(String reason) implements PayResult {
    }

    enum StatusResult { SUCCESS, FAILED, PENDING, NOT_FOUND }
}
