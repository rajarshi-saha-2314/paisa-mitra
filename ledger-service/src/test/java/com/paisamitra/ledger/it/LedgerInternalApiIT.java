package com.paisamitra.ledger.it;

import com.paisamitra.common.events.BillerResultMessage;
import com.paisamitra.ledger.billpay.BillPayService;
import com.paisamitra.ledger.billpay.BillResultService;
import com.paisamitra.ledger.config.ClockConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The postings settlement-service's batch jobs rely on: listed, idempotent, balanced, internal-only. */
class LedgerInternalApiIT extends AbstractLedgerIT {

    private static final String TOKEN = "test-internal-token";

    @Autowired BillPayService billPay;
    @Autowired BillResultService billResults;

    private String completedBillPayment(UUID agent, String biller, String accountRef, long amount) {
        var txn = billPay.initiate(agent, biller, accountRef, amount, null);
        UUID txnId = jdbc.queryForObject("select id from transactions where reference = ?", UUID.class, txn.reference());
        billResults.apply(new BillerResultMessage(txnId, txn.reference(), BillerResultMessage.Status.SUCCESS, "B-1", null,
                Instant.now()));
        return txn.reference();
    }

    private long balance(String type, UUID owner) {
        Long v = jdbc.query("select balance_paise * normal_sign from accounts where account_type = ? and owner_id = ?",
                rs -> rs.next() ? rs.getLong(1) : 0L, type, owner);
        return v == null ? 0 : v;
    }

    private org.springframework.test.web.servlet.ResultActions internalPost(String url, String body) throws Exception {
        return mvc.perform(post(url).header("X-Internal-Token", TOKEN).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void reconciliationListThenIdempotentSettlementOfTheMatchedAmount() throws Exception {
        UUID agent = UUID.randomUUID();
        topUps.topUp(OPS_USER, agent, 1_000_000);
        String ref = completedBillPayment(agent, "JIO_PREPAID", "9812345678", 19_900);
        LocalDate today = LocalDate.now(ClockConfig.BUSINESS_ZONE);

        mvc.perform(get("/internal/v1/bill-payments").param("billerCode", "JIO_PREPAID").param("date", today.toString())
                        .header("X-Internal-Token", TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.reference == '" + ref + "')].amountPaise").value(19900));

        UUID jio = BillResultService.billerOwnerId("JIO_PREPAID");
        long payableBefore = balance("BILLER_PAYABLE", jio);
        long bankBefore = balance("BANK_SETTLEMENT", new UUID(0, 0));
        String body = "{\"billerCode\":\"JIO_PREPAID\",\"businessDate\":\"%s\",\"amountPaise\":19900}".formatted(today);

        String settlementRef = json(internalPost("/internal/v1/settlements", body).andExpect(status().isCreated())
                .andExpect(jsonPath("$.externalRef").value("SETTLE-JIO_PREPAID-" + today)), "$.reference");
        internalPost("/internal/v1/settlements", body).andExpect(status().isOk())          // rerun: replayed, not re-posted
                .andExpect(jsonPath("$.replayed").value(true)).andExpect(jsonPath("$.reference").value(settlementRef));

        assertThat(balance("BILLER_PAYABLE", jio)).isEqualTo(payableBefore - 19_900);
        assertThat(balance("BANK_SETTLEMENT", new UUID(0, 0))).isEqualTo(bankBefore - 19_900);
        assertThat(jdbc.queryForObject("select count(*) from transactions where external_ref = ?", Long.class,
                "SETTLE-JIO_PREPAID-" + today)).isEqualTo(1);
    }

    @Test
    void settlingMoreThanWeOweIsRefused() throws Exception {
        internalPost("/internal/v1/settlements",
                "{\"billerCode\":\"TATA_PLAY\",\"businessDate\":\"2000-01-01\",\"amountPaise\":999999999}")
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("INSUFFICIENT_BALANCE"));
        assertThat(jdbc.queryForObject("select count(*) from transactions where external_ref = 'SETTLE-TATA_PLAY-2000-01-01'",
                Long.class)).isZero();
    }

    @Test
    void commissionPayoutMovesAccruedCommissionIntoFloatOnce() throws Exception {
        UUID agent = UUID.randomUUID();
        topUps.topUp(OPS_USER, agent, 1_000_000);
        completedBillPayment(agent, "BSES_DELHI", "1234567890", 199_900);   // accrues Rs 9.99
        long floatBefore = floatOf(agent);

        mvc.perform(get("/internal/v1/commission-payables").header("X-Internal-Token", TOKEN))
                .andExpect(jsonPath("$[?(@.agentId == '" + agent + "')].balancePaise").value(999));

        String body = "{\"agentId\":\"%s\",\"period\":\"2026-11\",\"amountPaise\":999}".formatted(agent);
        internalPost("/internal/v1/commission-payouts", body).andExpect(status().isCreated());
        internalPost("/internal/v1/commission-payouts", body).andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(true));

        assertThat(balance("AGENT_COMMISSION_PAYABLE", agent)).isZero();
        assertThat(floatOf(agent)).isEqualTo(floatBefore + 999);
        assertThat(jdbc.queryForObject("select coalesce(sum(amount_paise), 0) from journal_entries", Long.class)).isZero();
    }

    @Test
    void agentSeesAccruedCommissionEarningsAndPayoutsOnlyForThemselves() throws Exception {
        UUID agent = UUID.randomUUID();
        topUps.topUp(OPS_USER, agent, 1_000_000);
        String bill = completedBillPayment(agent, "BSES_DELHI", "1234567890", 199_900);   // +999
        completedBillPayment(agent, "JIO_PREPAID", "9812345678", 19_900);                // +398 (2%)
        getAs("/api/v1/ledger/agents/me/commission", agent, com.paisamitra.common.security.Role.AGENT)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accruedPaise").value(1_397))
                .andExpect(jsonPath("$.earnedThisMonthPaise").value(1_397))
                .andExpect(jsonPath("$.recent.length()").value(2))
                .andExpect(jsonPath("$.recent[1].reference").value(bill))
                .andExpect(jsonPath("$.recent[1].amountPaise").value(999));

        internalPost("/internal/v1/commission-payouts",
                "{\"agentId\":\"%s\",\"period\":\"2026-10\",\"amountPaise\":1397}".formatted(agent))
                .andExpect(status().isCreated());

        getAs("/api/v1/ledger/agents/me/commission", agent, com.paisamitra.common.security.Role.AGENT)
                .andExpect(jsonPath("$.accruedPaise").value(0))
                .andExpect(jsonPath("$.earnedThisMonthPaise").value(1_397))    // earnings, not net of payouts
                .andExpect(jsonPath("$.recent[0].type").value("COMMISSION_PAYOUT"))
                .andExpect(jsonPath("$.recent[0].amountPaise").value(-1_397));
        getAs("/api/v1/ledger/agents/me/commission", UUID.randomUUID(), com.paisamitra.common.security.Role.OPS)
                .andExpect(status().isForbidden());
    }

    @Test
    void billerPayablesArePerBillerOnlyTheSharedSystemAccountIsGoneForGood() {
        assertThat(jdbc.queryForObject("""
                select count(*) from accounts where account_type = 'BILLER_PAYABLE'
                and owner_id = '00000000-0000-0000-0000-000000000000'""", Long.class)).isZero();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update("""
                        insert into accounts (id, account_type, owner_id, normal_sign, allow_negative)
                        values (gen_random_uuid(), 'BILLER_PAYABLE', '00000000-0000-0000-0000-000000000000', -1, false)"""))
                .hasMessageContaining("biller_payable_is_per_biller");
    }

    @Test
    void internalEndpointsRequireTheToken() throws Exception {
        mvc.perform(get("/internal/v1/commission-payables")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_INTERNAL_TOKEN"));
        mvc.perform(get("/internal/v1/commission-payables").header("X-Internal-Token", "wrong"))
                .andExpect(status().isUnauthorized());
    }
}
