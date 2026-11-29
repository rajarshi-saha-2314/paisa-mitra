package com.paisamitra.ledger.account;

import com.paisamitra.common.error.ErrorCode;

/**
 * Chart of accounts (docs/ledger-design.md section 2).
 *
 * <p>{@code normalSign}: +1 = debit-normal (assets, expenses), -1 = credit-normal (liabilities). Entries are
 * signed (debit +, credit -), so a credit-normal account's displayed balance is its signed balance x -1.
 * AGENT_FLOAT and CUSTOMER_WALLET are LIABILITIES: e-money the platform owes the agent / customer.
 */
public enum AccountType {

    AGENT_FLOAT(-1, false, ErrorCode.INSUFFICIENT_FLOAT),
    CUSTOMER_WALLET(-1, false, ErrorCode.INSUFFICIENT_BALANCE),
    BANK_SETTLEMENT(1, true, null),
    BILLER_SUSPENSE(-1, false, ErrorCode.INSUFFICIENT_BALANCE),
    BILLER_PAYABLE(-1, false, ErrorCode.INSUFFICIENT_BALANCE),
    COMMISSION_EXPENSE(1, true, null),
    AGENT_COMMISSION_PAYABLE(-1, false, ErrorCode.INSUFFICIENT_BALANCE);

    private final int normalSign;
    private final boolean allowNegative;
    private final ErrorCode insufficientFundsCode;

    AccountType(int normalSign, boolean allowNegative, ErrorCode insufficientFundsCode) {
        this.normalSign = normalSign;
        this.allowNegative = allowNegative;
        this.insufficientFundsCode = insufficientFundsCode;
    }

    public int normalSign() {
        return normalSign;
    }

    public boolean allowNegative() {
        return allowNegative;
    }

    public ErrorCode insufficientFundsCode() {
        return insufficientFundsCode;
    }
}
