package com.paisamitra.settlement.it;

import org.junit.jupiter.api.Test;

import java.time.YearMonth;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Monthly payout: every agent's accrued commission is paid into float once per period. */
class CommissionPayoutJobIT extends AbstractSettlementIT {

    @Test
    void paysEachAgentTheirAccruedCommissionOncePerPeriod() {
        UUID a1 = UUID.randomUUID();
        UUID a2 = UUID.randomUUID();
        STUB.payables.add(Map.of("agentId", a1.toString(), "balancePaise", 999));
        STUB.payables.add(Map.of("agentId", a2.toString(), "balancePaise", 500));

        var run = runner.payout(YearMonth.of(2026, 10));

        assertThat(run.status()).isEqualTo("COMPLETED");
        assertThat(STUB.payoutPosts).extracting(p -> p.get("agentId") + "@" + p.get("period") + "=" + p.get("amountPaise"))
                .containsExactlyInAnyOrder(a1 + "@2026-10=999", a2 + "@2026-10=500");
        assertThat(jdbc.queryForObject("select count(*) from commission_payouts where period = '2026-10'", Long.class))
                .isEqualTo(2);

        runner.payout(YearMonth.of(2026, 10));   // accidental rerun: the ledger replays, our table doesn't duplicate

        assertThat(jdbc.queryForObject("select count(*) from commission_payouts where period = '2026-10'", Long.class))
                .isEqualTo(2);
        assertThat(jdbc.queryForObject("select sum(amount_paise) from commission_payouts where period = '2026-10'",
                Long.class)).isEqualTo(1_499);
    }
}
