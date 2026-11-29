package com.paisamitra.ledger.it;

import com.paisamitra.common.security.Role;
import com.paisamitra.ledger.limits.KycTier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Resume claim R5 (ledger side): no money leaves a wallet without the customer's OTP. */
class CashOutOtpIT extends AbstractLedgerIT {

    private UUID agent;
    private UUID customer;

    @BeforeEach
    void setUp() {
        agent = UUID.randomUUID();
        customer = UUID.randomUUID();
        topUps.topUp(OPS_USER, agent, 1_000_000);
        cashIns.cashIn(agent, customer, 500_000);   // wallet Rs 5,000
    }

    private String initiate(long amount) throws Exception {
        return json(postMoney("/api/v1/ledger/cash-outs",
                "{\"customerId\":\"%s\",\"amountPaise\":%d}".formatted(customer, amount), agent, Role.AGENT,
                UUID.randomUUID().toString())
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.state").value("AWAITING_OTP")), "$.reference");
    }

    private org.springframework.test.web.servlet.ResultActions confirm(String reference, String otp, UUID asAgent)
            throws Exception {
        return postMoney("/api/v1/ledger/cash-outs/" + reference + "/confirm", "{\"otp\":\"%s\"}".formatted(otp),
                asAgent, Role.AGENT, UUID.randomUUID().toString());
    }

    @Test
    void correctOtpCompletesTheCashOutAndPostsOnce() throws Exception {
        String ref = initiate(200_000);
        assertThat(walletOf(customer)).isEqualTo(500_000);   // nothing moves before consent

        confirm(ref, identity.otpFor(customer, ref), agent).andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("COMPLETED"));
        assertThat(walletOf(customer)).isEqualTo(300_000);
        assertThat(floatOf(agent)).isEqualTo(1_000_000 - 500_000 + 200_000);

        confirm(ref, identity.otpFor(customer, ref), agent).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TXN_INVALID_STATE"));
        getAs("/api/v1/ledger/transactions/" + ref, customer, Role.CUSTOMER).andExpect(status().isOk())
                .andExpect(jsonPath("$.history.length()").value(3));   // INITIATED -> AWAITING_OTP -> COMPLETED
    }

    @Test
    void wrongOtpMovesNoMoneyAndThreeWrongFailTheTransaction() throws Exception {
        String ref = initiate(100_000);
        confirm(ref, "000000", agent).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("OTP_INVALID")).andExpect(jsonPath("$.attemptsRemaining").value(2));
        confirm(ref, "000001", agent).andExpect(jsonPath("$.code").value("OTP_INVALID"));
        confirm(ref, "000002", agent).andExpect(jsonPath("$.code").value("OTP_ATTEMPTS_EXCEEDED"));

        assertThat(walletOf(customer)).isEqualTo(500_000);
        assertThat(jdbc.queryForObject("select state from transactions where reference = ?", String.class, ref))
                .isEqualTo("FAILED");
    }

    @Test
    void onlyTheInitiatingAgentCanConfirm() throws Exception {
        String ref = initiate(100_000);
        confirm(ref, identity.otpFor(customer, ref), UUID.randomUUID()).andExpect(status().isForbidden());
        assertThat(walletOf(customer)).isEqualTo(500_000);
    }

    @Test
    void minimumKycCustomersCannotWithdrawAndLimitsApply() throws Exception {
        postMoney("/api/v1/ledger/cash-outs", "{\"customerId\":\"%s\",\"amountPaise\":1100000}".formatted(customer),
                agent, Role.AGENT, UUID.randomUUID().toString())
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("KYC_LIMIT_EXCEEDED"))
                .andExpect(jsonPath("$.rule").value("Single cash-out"));

        identity.setTier(customer, KycTier.MIN_KYC);
        postMoney("/api/v1/ledger/cash-outs", "{\"customerId\":\"%s\",\"amountPaise\":10000}".formatted(customer),
                agent, Role.AGENT, UUID.randomUUID().toString())
                .andExpect(jsonPath("$.code").value("CASH_OUT_REQUIRES_FULL_KYC"));
    }
}
