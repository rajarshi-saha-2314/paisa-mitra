package com.paisamitra.ledger;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import com.paisamitra.ledger.account.Account;
import com.paisamitra.ledger.account.AccountType;
import com.paisamitra.ledger.limits.FullKycLimitPolicy;
import com.paisamitra.ledger.limits.LimitPolicies;
import com.paisamitra.ledger.limits.MinKycLimitPolicy;
import com.paisamitra.ledger.txn.TxnState;
import com.paisamitra.ledger.txn.TxnStateMachine;
import com.paisamitra.ledger.txn.TxnType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Accounts (normal sides), KYC limit strategies and the transaction state machine. */
class LedgerRulesTest {

    private static void assertCode(Runnable r, ErrorCode code) {
        assertThatThrownBy(r::run).isInstanceOfSatisfying(PaisaMitraException.class,
                e -> assertThat(e.code()).isEqualTo(code));
    }

    @Test
    void creditNormalAccountsDisplayPositiveAndCannotGoNegative() {
        Account wallet = new Account(UUID.randomUUID(), AccountType.CUSTOMER_WALLET, UUID.randomUUID(), 0);
        wallet.post(-50_000);                       // credit = balance up for a liability
        assertThat(wallet.displayBalance()).isEqualTo(50_000);
        assertCode(() -> wallet.post(+60_000), ErrorCode.INSUFFICIENT_BALANCE);
        assertThat(wallet.displayBalance()).isEqualTo(50_000);

        Account bank = new Account(UUID.randomUUID(), AccountType.BANK_SETTLEMENT, UUID.randomUUID(), 0);
        bank.post(-1);                              // asset may go negative (overdrawn bank)
        assertThat(bank.displayBalance()).isEqualTo(-1);
        assertThatThrownBy(() -> bank.post(Long.MIN_VALUE)).isInstanceOf(ArithmeticException.class);
    }

    @Test
    void minKycCapsBalanceAndForbidsCashOut() {
        var min = new MinKycLimitPolicy();
        assertThatCode(() -> min.checkCashIn(900_000, 100_000)).doesNotThrowAnyException();   // exactly Rs 10,000
        assertCode(() -> min.checkCashIn(900_000, 100_001), ErrorCode.KYC_LIMIT_EXCEEDED);
        assertCode(() -> min.checkCashIn(0, 1_000_001), ErrorCode.KYC_LIMIT_EXCEEDED);
        assertCode(() -> min.checkCashOut(100, 0), ErrorCode.CASH_OUT_REQUIRES_FULL_KYC);
    }

    @Test
    void fullKycEnforcesSingleAndDailyCashOutLimits() {
        var full = new FullKycLimitPolicy();
        assertThatCode(() -> full.checkCashOut(1_000_000, 1_500_000)).doesNotThrowAnyException();   // Rs 25,000 total
        assertCode(() -> full.checkCashOut(1_000_001, 0), ErrorCode.KYC_LIMIT_EXCEEDED);
        assertCode(() -> full.checkCashOut(1_000_000, 1_500_001), ErrorCode.KYC_LIMIT_EXCEEDED);
        assertCode(() -> full.checkCashIn(19_000_000, 1_000_001), ErrorCode.KYC_LIMIT_EXCEEDED);   // > Rs 2,00,000
    }

    @Test
    void everyTierNeedsExactlyOnePolicy() {
        assertThatThrownBy(() -> new LimitPolicies(List.of(new FullKycLimitPolicy())))
                .hasMessageContaining("No limit policy for MIN_KYC");
    }

    @ParameterizedTest
    @CsvSource({
            "CASH_IN, INITIATED, COMPLETED, true",
            "CASH_IN, INITIATED, AWAITING_OTP, false",
            "CASH_OUT, INITIATED, AWAITING_OTP, true",
            "CASH_OUT, AWAITING_OTP, COMPLETED, true",
            "CASH_OUT, AWAITING_OTP, FAILED, true",
            "CASH_OUT, INITIATED, COMPLETED, false",   // can't skip consent
            "CASH_OUT, COMPLETED, FAILED, false",      // terminal states are final
            "CASH_OUT, FAILED, COMPLETED, false",
            "FLOAT_TOPUP, INITIATED, COMPLETED, true",
            "BILL_PAY, INITIATED, FUNDS_BLOCKED, true",
            "BILL_PAY, FUNDS_BLOCKED, SENT_TO_BILLER, true",
            "BILL_PAY, FUNDS_BLOCKED, COMPLETED, true",    // result overtook the relay
            "BILL_PAY, SENT_TO_BILLER, UNKNOWN, true",
            "BILL_PAY, UNKNOWN, COMPLETED, true",
            "BILL_PAY, UNKNOWN, FAILED, true",
            "BILL_PAY, FAILED, REVERSED, true",
            "BILL_PAY, COMPLETED, REVERSED, false",       // a confirmed payment is never refunded by the machine
            "BILL_PAY, INITIATED, SENT_TO_BILLER, false", // can't dispatch without blocking funds first
            "BILL_PAY, REVERSED, COMPLETED, false"
    })
    void onlyLegalTransitionsAreAllowed(TxnType type, TxnState from, TxnState to, boolean allowed) {
        assertThat(TxnStateMachine.isAllowed(type, from, to)).isEqualTo(allowed);
    }
}
