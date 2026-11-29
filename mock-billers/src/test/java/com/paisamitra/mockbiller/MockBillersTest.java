package com.paisamitra.mockbiller;

import com.paisamitra.mockbiller.chaos.ChaosConfig;
import com.paisamitra.mockbiller.chaos.ChaosConfig.Chaos;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class MockBillersTest {

    @Autowired MockMvc mvc;
    @Autowired ChaosConfig chaos;

    @BeforeEach
    void calm() {
        chaos.set(Chaos.CALM);
    }

    @Test
    void eachBillerSpeaksItsOwnDialect() throws Exception {
        mvc.perform(post("/electricity/pay").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"consumerNumber\":\"1234567890\",\"amountPaise\":50000,\"clientRef\":\"R1\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.billerRef").exists());
        mvc.perform(post("/dth/pay").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"subscriberId\":\"1234567890\",\"amount\":\"199.00\",\"requestId\":\"R2\"}"))
                .andExpect(jsonPath("$.result").value("OK"));
        mvc.perform(post("/recharge/pay").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mobile\":\"9812345678\",\"amountPaise\":19900,\"txnRef\":\"R3\"}"))
                .andExpect(jsonPath("$.code").value(0));
        mvc.perform(get("/dth/status/R2")).andExpect(jsonPath("$.status").value("SUCCESS"));
        mvc.perform(get("/dth/status/NOPE")).andExpect(jsonPath("$.status").value("NOT_FOUND"));
    }

    @Test
    void repeatingAReferenceReplaysTheOriginalOutcome() throws Exception {
        String ref = UUID.randomUUID().toString();
        String body = "{\"consumerNumber\":\"1234567890\",\"amountPaise\":50000,\"clientRef\":\"%s\"}".formatted(ref);
        chaos.set(new Chaos(0, 1.0, 0, 0, 0, 0));   // first call: rejected
        mvc.perform(post("/electricity/pay").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(jsonPath("$.status").value("FAILED"));
        chaos.set(Chaos.CALM);                       // a retry must NOT turn into a fresh (successful) payment
        mvc.perform(post("/electricity/pay").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(jsonPath("$.status").value("FAILED"));
    }

    @Test
    void unavailableRecordsNothingAndTimeoutsStayPendingThenResolve() throws Exception {
        chaos.set(new Chaos(0, 0, 1.0, 0, 0, 0));
        mvc.perform(post("/recharge/pay").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mobile\":\"9812345678\",\"amountPaise\":19900,\"txnRef\":\"U1\"}"))
                .andExpect(status().isServiceUnavailable());
        mvc.perform(get("/recharge/status/U1")).andExpect(jsonPath("$.status").value("NOT_FOUND"));

        chaos.set(new Chaos(0, 0, 0, 1.0, 10, 300));   // accepted, answered late, pending for 300 ms
        mvc.perform(post("/recharge/pay").contentType(MediaType.APPLICATION_JSON)
                .content("{\"mobile\":\"9812345678\",\"amountPaise\":19900,\"txnRef\":\"T1\"}"));
        mvc.perform(get("/recharge/status/T1")).andExpect(jsonPath("$.status").value("PENDING"));
        Thread.sleep(400);
        mvc.perform(get("/recharge/status/T1")).andExpect(jsonPath("$.status").value("SUCCESS"));
    }

    @Test
    void dailyReportListsTodaysSuccessesWithDeterministicInjectedMismatches(
            @Autowired com.paisamitra.mockbiller.report.DailyReportGenerator reports) throws Exception {
        reports.configure(com.paisamitra.mockbiller.report.DailyReportGenerator.ReportConfig.CLEAN);
        for (int i = 0; i < 20; i++) {
            mvc.perform(post("/electricity/pay").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"consumerNumber\":\"1234567890\",\"amountPaise\":10000,\"clientRef\":\"RPT-" + i + "\"}"));
        }
        String today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")).toString();
        String clean = mvc.perform(get("/electricity/reports/daily").param("date", today))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        org.assertj.core.api.Assertions.assertThat(clean).startsWith("biller_txn_id,reference,account_ref,amount_paise,status,paid_at");
        long cleanRpt = clean.lines().filter(l -> l.contains(",RPT-")).count();
        org.assertj.core.api.Assertions.assertThat(cleanRpt).isEqualTo(20);

        reports.configure(new com.paisamitra.mockbiller.report.DailyReportGenerator.ReportConfig(0.3, 2, 0.2));
        String dirty1 = mvc.perform(get("/electricity/reports/daily").param("date", today)).andReturn().getResponse().getContentAsString();
        String dirty2 = mvc.perform(get("/electricity/reports/daily").param("date", today)).andReturn().getResponse().getContentAsString();
        org.assertj.core.api.Assertions.assertThat(dirty1).isEqualTo(dirty2);   // deterministic
        org.assertj.core.api.Assertions.assertThat(dirty1.lines().filter(l -> l.contains(",RPT-")).count()).isLessThan(20);
        org.assertj.core.api.Assertions.assertThat(dirty1.lines().filter(l -> l.contains("PHANTOM-")).count()).isEqualTo(2);
        reports.configure(com.paisamitra.mockbiller.report.DailyReportGenerator.ReportConfig.CLEAN);
    }
}
