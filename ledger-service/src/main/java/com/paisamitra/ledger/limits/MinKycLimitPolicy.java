package com.paisamitra.ledger.limits;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import org.springframework.stereotype.Component;

import static com.paisamitra.common.dto.Money.rupeesToPaise;

/** Minimum-KYC wallets: small balances, and (as per RBI rules for such wallets) NO cash withdrawal. */
@Component
public class MinKycLimitPolicy implements LimitPolicy {

    static final long MAX_BALANCE = rupeesToPaise(10_000);
    static final long MAX_SINGLE_CASH_IN = rupeesToPaise(10_000);

    @Override
    public KycTier tier() {
        return KycTier.MIN_KYC;
    }

    @Override
    public void checkCashIn(long walletBalancePaise, long amountPaise) {
        if (amountPaise > MAX_SINGLE_CASH_IN) {
            throw limitExceeded("Single cash-in", MAX_SINGLE_CASH_IN);
        }
        if (Math.addExact(walletBalancePaise, amountPaise) > MAX_BALANCE) {
            throw limitExceeded("Wallet balance", MAX_BALANCE);
        }
    }

    @Override
    public void checkCashOut(long amountPaise, long cashedOutTodayPaise) {
        throw new PaisaMitraException(ErrorCode.CASH_OUT_REQUIRES_FULL_KYC,
                "Cash withdrawal needs full KYC. Complete Aadhaar biometric verification first.");
    }
}
