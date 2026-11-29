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
    }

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
