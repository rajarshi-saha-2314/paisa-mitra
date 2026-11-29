package com.paisamitra.settlement.it;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Resume claim R10: the biller's file with injected mismatches → exactly the right exceptions, rerun-safe. */
class BillerReconJobIT extends AbstractSettlementIT {

    private static final LocalDate DAY = LocalDate.of(2026, 11, 20);

    private void scriptDay() {
        biller("BSES_DELHI", "ELECTRICITY");
        ledgerHas("BSES_DELHI", "R1", 10_000);
        ledgerHas("BSES_DELHI", "R2", 20_000);
        ledgerHas("BSES_DELHI", "R3", 30_000);   // biller never reports it
        ledgerHas("BSES_DELHI", "R4", 40_000);
        billerReports("electricity",
                row("R1", 10_000),                 // matches
                row("R2", 25_000),                 // biller says a different amount
                row("R4", 40_000),                 // matches
                row("PHANTOM-1", 9_900));          // a payment we never made
    }

    private Map<String, String> results() {
        return jdbc.queryForList("select reference, result from recon_items where biller_code = 'BSES_DELHI' and business_date = ?",
                Date.valueOf(DAY)).stream().collect(Collectors.toMap(r -> (String) r.get("reference"), r -> (String) r.get("result")));
    }

    private List<Map<String, Object>> exceptions() {
        return jdbc.queryForList("""
                select reference, type, our_amount_paise, their_amount_paise, status from recon_exceptions
                where biller_code = 'BSES_DELHI' and business_date = ? order by reference""", Date.valueOf(DAY));
    }

    @Test
    void classifiesEveryReferenceAndRaisesExactlyTheMismatchesAsExceptions() {
        scriptDay();

        var runs = runner.reconcile(DAY);

        assertThat(runs).singleElement().satisfies(r -> assertThat(r.status()).isEqualTo("COMPLETED"));
        assertThat(results()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "R1", "MATCHED", "R4", "MATCHED",
                "R2", "AMOUNT_MISMATCH",
                "R3", "MISSING_THEIRS",
                "PHANTOM-1", "MISSING_OURS"));
        assertThat(exceptions()).extracting(e -> e.get("reference") + ":" + e.get("type"))
                .containsExactly("PHANTOM-1:MISSING_OURS", "R2:AMOUNT_MISMATCH", "R3:MISSING_THEIRS");
        assertThat(exceptions().get(1)).containsEntry("our_amount_paise", 20_000L).containsEntry("their_amount_paise", 25_000L);
        // The ops gauge reports exactly what is OPEN (other tests may already have resolved some on this date).
        assertThat(registry.get("paisamitra.recon.exceptions.open").gauge().value()).isEqualTo(
                jdbc.queryForObject("select count(*) from recon_exceptions where status = 'OPEN'", Long.class).doubleValue())
                .isGreaterThanOrEqualTo(2);
    }

    @org.springframework.beans.factory.annotation.Autowired io.micrometer.core.instrument.MeterRegistry registry;

    @Test
    void rerunsAreIdempotentAndResolvedExceptionsStayResolved() throws Exception {
        scriptDay();
        runner.reconcile(DAY);

        String r3Id = jdbc.queryForObject("""
                select id::text from recon_exceptions where business_date = ? and reference = 'R3'""", String.class,
                Date.valueOf(DAY));
        mvc.perform(post("/api/v1/settlement/recon-exceptions/" + r3Id + "/resolve")
                        .header("Authorization", "Bearer " + token("OPS")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"Biller confirmed by phone; included in tomorrow's file\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RESOLVED"));

        runner.reconcile(DAY);   // ops reruns the day

        assertThat(results()).hasSize(5);
        assertThat(exceptions()).hasSize(3);
        assertThat(exceptions()).filteredOn(e -> "R3".equals(e.get("reference")))
                .singleElement().satisfies(e -> assertThat(e.get("status")).isEqualTo("RESOLVED"));
        mvc.perform(get("/api/v1/settlement/recon-exceptions").param("date", DAY.toString())
                        .header("Authorization", "Bearer " + token("OPS")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void crossMidnightPaymentsAreTimingDifferencesNotExceptionsAndArePaidOnTheBillersDay() {
        LocalDate d1 = LocalDate.of(2026, 11, 23);
        LocalDate d2 = d1.plusDays(1);
        LocalDate d3 = d2.plusDays(1);
        biller("BSES_DELHI", "ELECTRICITY");
        ledgerHasOn("BSES_DELHI", d1, "P0", 10_000);     // we started it at 23:59 on the 23rd...
        billerReportsOn("electricity", d1);               // ...and at the 23rd's recon the biller hasn't paid it yet
        billerReportsOn("electricity", d2);
        runner.reconcile(d1);
        assertThat(exceptionTypes(d1)).containsExactly("P0:MISSING_THEIRS:OPEN");

        ledgerHasOn("BSES_DELHI", d2, "A", 20_000);
        ledgerHasOn("BSES_DELHI", d2, "N", 30_000);      // started 23:58 on the 24th, paid on the 25th
        billerReportsOn("electricity", d2, row("A", 20_000), row("P0", 10_000));   // P0 paid at 00:01 on the 24th
        billerReportsOn("electricity", d3, row("N", 30_000));

        runner.reconcile(d2);

        assertThat(jdbc.queryForList("select reference || ':' || result || ':' || coalesce(cast(matched_on as varchar), '-')"
                + " from recon_items where business_date = ? order by reference", String.class, Date.valueOf(d2)))
                .containsExactly("A:MATCHED:-", "N:CARRIED_OVER:2026-11-25", "P0:MATCHED:2026-11-23");
        assertThat(exceptionTypes(d2)).isEmpty();                               // nothing for ops to chase
        assertThat(jdbc.queryForObject("""
                select status || ' / ' || resolution_note from recon_exceptions
                where business_date = ? and reference = 'P0'""", String.class, Date.valueOf(d1)))
                .startsWith("RESOLVED / Auto-resolved: paid after midnight");   // yesterday's false alarm cleared

        runner.settle(d2);

        // The biller's 24th: A + P0. N is paid with the 25th, when the biller's file and ours agree.
        assertThat(STUB.settlementPosts).extracting(p -> p.get("billerCode") + "@" + p.get("businessDate") + "="
                + p.get("amountPaise")).containsExactly("BSES_DELHI@2026-11-24=30000");
    }

    private List<String> exceptionTypes(LocalDate day) {
        return jdbc.queryForList("select reference || ':' || type || ':' || status from recon_exceptions"
                + " where business_date = ? order by reference", String.class, Date.valueOf(day));
    }

    @Test
    void opsApiRunsJobsAndIsClosedToAgents() throws Exception {
        biller("BSES_DELHI", "ELECTRICITY");
        LocalDate quiet = LocalDate.of(2026, 11, 21);
        String body = mvc.perform(post("/api/v1/settlement/jobs/recon/run").param("date", quiet.toString())
                        .header("Authorization", "Bearer " + token("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("COMPLETED"))
                .andReturn().getResponse().getContentAsString();
        Number executionId = com.jayway.jsonpath.JsonPath.read(body, "$[0].executionId");
        mvc.perform(get("/api/v1/settlement/jobs/" + executionId).header("Authorization", "Bearer " + token("OPS")))
                .andExpect(jsonPath("$.job").value("billerReconJob"))
                .andExpect(jsonPath("$.steps.length()").value(5));

        mvc.perform(post("/api/v1/settlement/jobs/recon/run").param("date", quiet.toString())
                        .header("Authorization", "Bearer " + token("AGENT")))
                .andExpect(status().isForbidden());
    }
}
