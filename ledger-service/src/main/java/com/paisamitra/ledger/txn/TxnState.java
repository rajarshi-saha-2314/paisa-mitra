package com.paisamitra.ledger.txn;

public enum TxnState {
    INITIATED,
    /** Cash-out: waiting for the customer's OTP. */
    AWAITING_OTP,
    /** Bill pay: agent float moved to BILLER_SUSPENSE; dispatch message in the outbox. */
    FUNDS_BLOCKED,
    /** Bill pay: dispatch message published to biller-service. */
    SENT_TO_BILLER,
    /** Bill pay: biller outcome unclear; the reconciliation poller will resolve it. Money stays in suspense. */
    UNKNOWN,
    /** Success (bill pay: biller confirmed; settled to BILLER_PAYABLE, commission accrued). */
    COMPLETED,
    FAILED,
    /** Bill pay: the failed payment's funds were returned from suspense to the agent's float. */
    REVERSED;

    public boolean isTerminal() {
        return this == COMPLETED || this == REVERSED || this == FAILED;
    }
}
