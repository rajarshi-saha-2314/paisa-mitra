package com.paisamitra.ledger.billpay;

import com.paisamitra.common.events.BillerType;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CommissionRulesTest {

    private final CommissionRule.Rules rules = new CommissionRule.Rules(List.of(
            new CommissionRule.Electricity(), new CommissionRule.Dth(), new CommissionRule.Recharge()));

    @ParameterizedTest(name = "{0} bill of {1} paise -> {2} paise commission")
    @CsvSource({
            "ELECTRICITY, 199900, 999",      // 0.5% of Rs 1,999 = Rs 9.995 -> rounded DOWN to Rs 9.99
            "ELECTRICITY, 10000, 200",       // 0.5% = Rs 0.50 -> minimum Rs 2
            "ELECTRICITY, 1000000, 2500",    // 0.5% = Rs 50 -> capped at Rs 25
            "DTH, 19900, 500",               // flat Rs 5
            "DTH, 500000, 500",
            "RECHARGE, 19900, 398",          // 2% of Rs 199 = Rs 3.98
            "RECHARGE, 99, 1",               // 2% of 99 paise = 1.98 -> 1 (round down)
            "RECHARGE, 500000, 2000"         // 2% = Rs 100 -> capped at Rs 20
    })
    void ratesFollowTheApprovedTable(BillerType type, long amountPaise, long expected) {
        assertThat(rules.commissionPaise(type, amountPaise)).isEqualTo(expected);
    }
}
