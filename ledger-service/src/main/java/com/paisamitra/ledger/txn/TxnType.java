package com.paisamitra.ledger.txn;

public enum TxnType {
    FLOAT_TOPUP,
    CASH_IN,
    CASH_OUT,
    BILL_PAY,
    /** Platform pays a biller what it owes for a reconciled business day. */
    SETTLEMENT,
    /** Accrued agent commission moved into the agent's float. */
    COMMISSION_PAYOUT
}
