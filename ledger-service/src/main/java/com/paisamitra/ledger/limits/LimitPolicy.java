package com.paisamitra.ledger.limits;

import com.paisamitra.common.dto.Money;
import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;

import java.util.Map;

/**
 * Strategy pattern: one implementation per KYC tier. Transaction services ask the resolver for the
 * customer's policy and call it, with no if/else on tiers scattered through the code. A new tier (or a rule
 * change from RBI) means one new or edited class.
 */
public interface LimitPolicy {

    KycTier tier();

    /** @param walletBalancePaise the customer's current displayed balance */
    void checkCashIn(long walletBalancePaise, long amountPaise);

    /** @param cashedOutTodayPaise completed cash-outs today (Indian business day) */
    void checkCashOut(long amountPaise, long cashedOutTodayPaise);

    default PaisaMitraException limitExceeded(String rule, long limitPaise) {
        return new PaisaMitraException(ErrorCode.KYC_LIMIT_EXCEEDED,
                rule + " limit for " + tier() + " is " + Money.formatRupees(limitPaise),
                Map.of("rule", rule, "limitPaise", limitPaise, "tier", tier().name()));
    }
}
