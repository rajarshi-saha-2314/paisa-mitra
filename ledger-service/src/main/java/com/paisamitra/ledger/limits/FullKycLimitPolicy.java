package com.paisamitra.ledger.limits;

import org.springframework.stereotype.Component;

import static com.paisamitra.common.dto.Money.rupeesToPaise;

@Component
public class FullKycLimitPolicy implements LimitPolicy {

    static final long MAX_BALANCE = rupeesToPaise(200_000);
    static final long MAX_SINGLE_CASH_IN = rupeesToPaise(50_000);
    static final long MAX_SINGLE_CASH_OUT = rupeesToPaise(10_000);
    static final long MAX_DAILY_CASH_OUT = rupeesToPaise(25_000);

    @Override
    public KycTier tier() {
        return KycTier.FULL_KYC;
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
        if (amountPaise > MAX_SINGLE_CASH_OUT) {
            throw limitExceeded("Single cash-out", MAX_SINGLE_CASH_OUT);
        }
        if (Math.addExact(cashedOutTodayPaise, amountPaise) > MAX_DAILY_CASH_OUT) {
            throw limitExceeded("Daily cash-out", MAX_DAILY_CASH_OUT);
        }
    }
}
