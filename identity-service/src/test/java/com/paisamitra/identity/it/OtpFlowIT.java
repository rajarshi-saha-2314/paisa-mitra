package com.paisamitra.identity.it;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import com.paisamitra.identity.otp.OtpKey;
import com.paisamitra.identity.otp.OtpPurpose;
import com.paisamitra.identity.otp.OtpService;
import com.paisamitra.identity.otp.sender.DevLoggingOtpSender;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Cash-out consent OTP end to end, against real Redis + Postgres (resume claim R5). */
class OtpFlowIT extends AbstractIntegrationTest {

    @Autowired OtpService otpService;
    @Autowired ApplicationContext context;

    private Agent agent;
    private Customer customer;

    @BeforeEach
    void setUp() throws Exception {
        agent = newAgent();
        customer = onboardCustomer(agent);
        redis.delete("otp:cooldown:CASH_OUT:" + customer.id());   // independent of earlier sends
    }

    private String sendBody(String ref, long amount) {
        return """
                {"customerId":"%s","purpose":"CASH_OUT","referenceId":"%s","amountPaise":%d,"agentId":"%s"}"""
                .formatted(customer.id(), ref, amount, agent.id());
    }

    private String verifyBody(String ref, long amount, String otp) {
        return """
                {"customerId":"%s","purpose":"CASH_OUT","referenceId":"%s","amountPaise":%d,"otp":"%s"}"""
                .formatted(customer.id(), ref, amount, otp);
    }

    @Test
    void correctOtpVerifiesOnceThenReportsAlreadyUsed() throws Exception {
        internalPost("/internal/v1/otp/send", sendBody("TXN-1", 50_000)).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.expiresAt").exists());
        String otp = sms.lastOtp(customer.phone());
        assertThat(sms.lastMessage(customer.phone())).contains("Rs 500.00", "AG");

        // Stored only as an HMAC with a 5-minute TTL.
        String key = new OtpKey(OtpPurpose.CASH_OUT, customer.id(), "TXN-1").redisKey();
        assertThat(redis.opsForHash().get(key, "mac")).isNotEqualTo(otp);
        assertThat(redis.getExpire(key)).isBetween(290L, 300L);

        internalPost("/internal/v1/otp/verify", verifyBody("TXN-1", 50_000, otp))
                .andExpect(status().isOk()).andExpect(jsonPath("$.verified").value(true));
        internalPost("/internal/v1/otp/verify", verifyBody("TXN-1", 50_000, otp))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OTP_ALREADY_USED"));
    }

    @Test
    void differentAmountCountsAsWrongAndThreeWrongInvalidateTheOtp() throws Exception {
        internalPost("/internal/v1/otp/send", sendBody("TXN-2", 50_000)).andExpect(status().isAccepted());
        String otp = sms.lastOtp(customer.phone());

        internalPost("/internal/v1/otp/verify", verifyBody("TXN-2", 500_000, otp))   // right code, 10x amount
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("OTP_INVALID"))
                .andExpect(jsonPath("$.attemptsRemaining").value(2));
        internalPost("/internal/v1/otp/verify", verifyBody("TXN-2", 50_000, "000000"))
                .andExpect(jsonPath("$.attemptsRemaining").value(1));
        internalPost("/internal/v1/otp/verify", verifyBody("TXN-2", 50_000, "000001"))
                .andExpect(jsonPath("$.code").value("OTP_ATTEMPTS_EXCEEDED"));
        // Even the correct OTP is now dead.
        internalPost("/internal/v1/otp/verify", verifyBody("TXN-2", 50_000, otp))
                .andExpect(jsonPath("$.code").value("OTP_ATTEMPTS_EXCEEDED"));
    }

    @Test
    void expiredAndNeverIssuedAreDistinguished() throws Exception {
        internalPost("/internal/v1/otp/send", sendBody("TXN-3", 50_000)).andExpect(status().isAccepted());
        String otp = sms.lastOtp(customer.phone());
        redis.delete(new OtpKey(OtpPurpose.CASH_OUT, customer.id(), "TXN-3").redisKey());   // simulate the 5-min TTL

        internalPost("/internal/v1/otp/verify", verifyBody("TXN-3", 50_000, otp))
                .andExpect(status().isGone()).andExpect(jsonPath("$.code").value("OTP_EXPIRED"));
        internalPost("/internal/v1/otp/verify", verifyBody("TXN-NEVER", 50_000, otp))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("OTP_NOT_FOUND"));
    }

    @Test
    void resendGapAndSendLimitAreEnforced() throws Exception {
        internalPost("/internal/v1/otp/send", sendBody("TXN-4", 50_000)).andExpect(status().isAccepted());
        internalPost("/internal/v1/otp/send", sendBody("TXN-4", 50_000))
                .andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("OTP_RESEND_TOO_SOON"));
        for (int i = 0; i < 2; i++) {
            redis.delete("otp:cooldown:CASH_OUT:" + customer.id());
            internalPost("/internal/v1/otp/send", sendBody("TXN-4", 50_000)).andExpect(status().isAccepted());
        }
        redis.delete("otp:cooldown:CASH_OUT:" + customer.id());
        internalPost("/internal/v1/otp/send", sendBody("TXN-4", 50_000))
                .andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("OTP_RATE_LIMITED"));
    }

    @Test
    void tenConcurrentVerifiesOfTheCorrectOtpSucceedExactlyOnce() throws Exception {
        otpService.sendCashOutOtp(customer.id(), "TXN-5", 50_000, agent.id());
        String otp = sms.lastOtp(customer.phone());
        OtpKey key = new OtpKey(OtpPurpose.CASH_OUT, customer.id(), "TXN-5");

        List<Callable<String>> calls = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            calls.add(() -> {
                try {
                    otpService.verify(key, 50_000, otp);
                    return "OK";
                } catch (PaisaMitraException e) {
                    return e.code().name();
                }
            });
        }
        List<String> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(10)) {
            for (Future<String> f : pool.invokeAll(calls)) {
                results.add(f.get());
            }
        }
        assertThat(results).filteredOn("OK"::equals).hasSize(1);
        assertThat(results).filteredOn(r -> !r.equals("OK")).containsOnly(ErrorCode.OTP_ALREADY_USED.name());
    }

    @Test
    void internalEndpointsRequireTheInternalToken() throws Exception {
        mvc.perform(post("/internal/v1/otp/send").contentType("application/json").content(sendBody("TXN-6", 1)))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_INTERNAL_TOKEN"));
        mvc.perform(post("/internal/v1/otp/send").contentType("application/json").content(sendBody("TXN-6", 1))
                        .header("X-Internal-Token", "wrong"))
                .andExpect(status().isUnauthorized());
        // A user's JWT is not accepted on internal endpoints.
        mvc.perform(post("/internal/v1/otp/send").contentType("application/json").content(sendBody("TXN-6", 1))
                        .header("Authorization", "Bearer " + agent.token()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void otpCodesAreNeverLoggedOutsideTheDevProfile() {
        assertThat(context.getBeansOfType(DevLoggingOtpSender.class)).isEmpty();
    }
}
