package com.paisamitra.biller.payment;

public enum PaymentStatus {
    /** Biller call in flight right now. */
    PROCESSING,
    /** Last attempt never reached the biller; JMS will redeliver and we'll try again. */
    RETRY_PENDING,
    SUCCESS,
    FAILED,
    /** Outcome unclear: owned by the reconciliation poller until the biller tells us. */
    UNKNOWN;

    public boolean isFinal() {
        return this == SUCCESS || this == FAILED;
    }
}
