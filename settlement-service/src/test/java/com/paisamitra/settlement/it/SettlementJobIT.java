package com.paisamitra.settlement.it;

import org.junit.jupiter.api.Test;

import java.sql.Date;
import java.time.LocalDate;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Settlement pays each biller exactly the recon-MATCHED amount, once. */
class SettlementJobIT extends AbstractSettlementIT {

    private static final LocalDate DAY = LocalDate.of(2026, 11, 22);

    @Test
    void paysOnlyMatchedAmountsPerBillerAndNeverTwice() {
        biller("BSES_DELHI", "ELECTRICITY");
        biller("JIO_PREPAID", "RECHARGE");
        biller("TATA_PLAY", "DTH");
        ledgerHas("BSES_DELHI", "B1", 10_000);
        ledgerHas("BSES_DELHI", "B2", 20_000);
        billerReports("electricity", MRow.of("B1", 10_000), MRow.of("B2", 99_999));   // B2 mismatched: NOT paid
        ledgerHas("JIO_PREPAID", "J1", 5_000);
        ledgerHas("JIO_PREPAID", "J2", 7_000);
        billerReports("recharge", MRow.of("J1", 5_000), MRow.of("J2", 7_000));
        ledgerHas("TATA_PLAY", "T1", 3_000);                                         // biller lost it: nothing matched
        runner.reconcile(DAY);

        var run = runner.settle(DAY);

        assertThat(run.status()).isEqualTo("COMPLETED");
        assertThat(STUB.settlementPosts).extracting(p -> p.get("billerCode") + "=" + p.get("amountPaise"))
                .containsExactlyInAnyOrder("BSES_DELHI=10000", "JIO_PREPAID=12000");     // TATA_PLAY: nothing to pay
        assertThat(jdbc.queryForList("select biller_code, amount_paise, matched_count from settlements where business_date = ?",
                Date.valueOf(DAY))).hasSize(2)
                .anySatisfy(r -> assertThat(r).containsAllEntriesOf(Map.of("biller_code", "JIO_PREPAID",
                        "amount_paise", 12_000L, "matched_count", 2)));

        runner.settle(DAY);   // rerun

        assertThat(STUB.settlementPosts).hasSize(2);   // no second payment
    }

    /** Small helper so the test reads as data. */
    static final class MRow {
        static String of(String ref, long paise) {
            return row(ref, paise);
        }
    }
}
