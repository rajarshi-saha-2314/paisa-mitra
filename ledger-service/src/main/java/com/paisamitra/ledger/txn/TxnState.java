package com.paisamitra.ledger.txn;

public enum TxnState {
    INITIATED,
    AWAITING_OTP,
    COMPLETED,
    FAILED;

    public boolean isTerminal() {
        return this == COMPLETED || this == FAILED;
    }
}
