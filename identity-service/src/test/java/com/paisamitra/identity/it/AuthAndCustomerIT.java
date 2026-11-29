package com.paisamitra.identity.it;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Login, lockout, refresh-token rotation/reuse, customer MPIN, masked lookup and Aadhaar storage. */
class AuthAndCustomerIT extends AbstractIntegrationTest {

    private String refreshTokenOf(String loginId, String password) throws Exception {
        return json(postJson("/api/v1/auth/login",
                "{\"loginId\":\"%s\",\"password\":\"%s\"}".formatted(loginId, password), null), "$.refreshToken");
    }

    private org.springframework.test.web.servlet.ResultActions lookup(String phone, String token) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/customers")
                .param("phone", phone).header("Authorization", "Bearer " + token));
    }

    private String refreshBody(String token) {
        return "{\"refreshToken\":\"%s\"}".formatted(token);
    }

    @Test
    void unknownUserAndWrongPasswordGetTheSameProblemDetail() throws Exception {
        Agent agent = newAgent();
        postJson("/api/v1/auth/login", "{\"loginId\":\"+919000000001\",\"password\":\"x\"}", null)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.title").exists());
        postJson("/api/v1/auth/login", "{\"loginId\":\"%s\",\"password\":\"wrong-pass\"}".formatted(agent.phone()), null)
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }

    @Test
    void fifthWrongPasswordLocksEvenTheCorrectPasswordUntilExpiry() throws Exception {
        Agent agent = newAgent();
        String wrong = "{\"loginId\":\"%s\",\"password\":\"wrong-pass\"}".formatted(agent.phone());
        for (int i = 0; i < 4; i++) {
            postJson("/api/v1/auth/login", wrong, null).andExpect(status().isUnauthorized());
        }
        postJson("/api/v1/auth/login", wrong, null).andExpect(status().isLocked())
                .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"));
        String right = "{\"loginId\":\"%s\",\"password\":\"%s\"}".formatted(agent.phone(), agent.password());
        postJson("/api/v1/auth/login", right, null).andExpect(status().isLocked());

        jdbc.update("update user_accounts set locked_until = now() - interval '1 second' where id = ?", agent.id());
        postJson("/api/v1/auth/login", right, null).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select failed_login_count from user_accounts where id = ?", Integer.class,
                agent.id())).isZero();
    }

    @Test
    void refreshRotatesAndReuseRevokesTheWholeFamily() throws Exception {
        Agent agent = newAgent();
        String r1 = refreshTokenOf(agent.phone(), agent.password());

        String r2 = json(postJson("/api/v1/auth/refresh", refreshBody(r1), null).andExpect(status().isOk()),
                "$.refreshToken");
        assertThat(r2).isNotEqualTo(r1);
        assertThat(redis.keys("rt:*")).noneMatch(k -> k.contains(r1) || k.contains(r2));   // stored hashed

        // r1 replayed (stolen?) -> 401 AND the legitimate r2 dies with it.
        postJson("/api/v1/auth/refresh", refreshBody(r1), null).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));
        postJson("/api/v1/auth/refresh", refreshBody(r2), null).andExpect(status().isUnauthorized());
    }

    @Test
    void logoutRevokesTheRefreshToken() throws Exception {
        Agent agent = newAgent();
        String r = refreshTokenOf(agent.phone(), agent.password());
        postJson("/api/v1/auth/logout", refreshBody(r), null).andExpect(status().isNoContent());
        postJson("/api/v1/auth/refresh", refreshBody(r), null).andExpect(status().isUnauthorized());
        postJson("/api/v1/auth/logout", refreshBody("unknown-token"), null).andExpect(status().isNoContent());
    }

    @Test
    void rolesAndTokensAreEnforcedWithProblemDetails() throws Exception {
        Agent agent = newAgent();
        postJson("/api/v1/agents", "{}", agent.token()).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        getWith("/api/v1/me", "not-a-jwt").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        getWith("/api/v1/me", agent.token()).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("AGENT"));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/.well-known/jwks.json"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.keys[0].kty").value("RSA"))
                .andExpect(jsonPath("$.keys[0].d").doesNotExist());   // never the private part
    }

    @Test
    void customerSetsOwnMpinViaOtpThenLogsIn() throws Exception {
        Agent agent = newAgent();
        Customer c = onboardCustomer(agent);
        assertThat(sms.lastMessage(c.phone())).contains("set your MPIN");   // sent after commit

        String loginBody = "{\"phone\":\"%s\",\"mpin\":\"4829\"}".formatted(c.phone());
        postJson("/api/v1/auth/customer/login", loginBody, null).andExpect(status().isUnauthorized());

        String otp = sms.lastOtp(c.phone());
        postJson("/api/v1/auth/customer/mpin",
                "{\"phone\":\"%s\",\"otp\":\"%s\",\"newMpin\":\"1234\"}".formatted(c.phone(), otp), null)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("WEAK_MPIN"));
        // The weak attempt didn't burn the OTP.
        postJson("/api/v1/auth/customer/mpin",
                "{\"phone\":\"%s\",\"otp\":\"%s\",\"newMpin\":\"4829\"}".formatted(c.phone(), otp), null)
                .andExpect(status().isNoContent());

        postJson("/api/v1/auth/customer/login", loginBody, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.user.role").value("CUSTOMER"));
        // Customers can't use the staff/agent password endpoint.
        postJson("/api/v1/auth/login", "{\"loginId\":\"%s\",\"password\":\"4829\"}".formatted(c.phone()), null)
                .andExpect(status().isUnauthorized());
    }

    @Test
    void tenWrongMpinsBlockUntilOtpResetWhichAlsoRevokesSessions() throws Exception {
        Agent agent = newAgent();
        Customer c = onboardCustomer(agent);
        postJson("/api/v1/auth/customer/mpin", "{\"phone\":\"%s\",\"otp\":\"%s\",\"newMpin\":\"4829\"}"
                .formatted(c.phone(), sms.lastOtp(c.phone())), null).andExpect(status().isNoContent());
        String session = json(postJson("/api/v1/auth/customer/login",
                "{\"phone\":\"%s\",\"mpin\":\"4829\"}".formatted(c.phone()), null), "$.refreshToken");

        String wrong = "{\"phone\":\"%s\",\"mpin\":\"9071\"}".formatted(c.phone());
        for (int i = 1; i <= 4; i++) {
            postJson("/api/v1/auth/customer/login", wrong, null).andExpect(status().isUnauthorized());
        }
        postJson("/api/v1/auth/customer/login", wrong, null).andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"));
        jdbc.update("update user_accounts set locked_until = now() - interval '1 second' where id = ?", c.id());
        for (int i = 6; i <= 9; i++) {
            postJson("/api/v1/auth/customer/login", wrong, null).andExpect(status().isUnauthorized());
        }
        postJson("/api/v1/auth/customer/login", wrong, null).andExpect(jsonPath("$.code").value("MPIN_BLOCKED"));
        postJson("/api/v1/auth/customer/login", "{\"phone\":\"%s\",\"mpin\":\"4829\"}".formatted(c.phone()), null)
                .andExpect(jsonPath("$.code").value("MPIN_BLOCKED"));

        redis.delete("otp:cooldown:MPIN_SETUP:" + c.id());
        postJson("/api/v1/auth/customer/mpin/otp", "{\"phone\":\"%s\"}".formatted(c.phone()), null)
                .andExpect(status().isAccepted());
        postJson("/api/v1/auth/customer/mpin", "{\"phone\":\"%s\",\"otp\":\"%s\",\"newMpin\":\"7305\"}"
                .formatted(c.phone(), sms.lastOtp(c.phone())), null).andExpect(status().isNoContent());

        postJson("/api/v1/auth/customer/login", "{\"phone\":\"%s\",\"mpin\":\"7305\"}".formatted(c.phone()), null)
                .andExpect(status().isOk());
        postJson("/api/v1/auth/refresh", refreshBody(session), null).andExpect(status().isUnauthorized());
    }

    @Test
    void mpinOtpRequestLooksTheSameForUnknownPhones() throws Exception {
        postJson("/api/v1/auth/customer/mpin/otp", "{\"phone\":\"+919000000002\"}", null)
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.message").value("If this number is registered, an OTP has been sent."));
    }

    @Test
    void phoneLookupIsMaskedAndRateLimitedPerAgent() throws Exception {
        Agent agent = newAgent();
        Customer c = onboardCustomer(agent);
        lookup(c.phone(), agent.token())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.maskedName").value("S*** D***"))
                .andExpect(jsonPath("$.maskedPhone").value("+91******" + c.phone().substring(9)))
                .andExpect(jsonPath("$.fullName").doesNotExist())
                .andExpect(jsonPath("$.phone").doesNotExist());
        for (int i = 2; i <= 20; i++) {
            lookup(c.phone(), agent.token()).andExpect(status().isOk());
        }
        lookup(c.phone(), agent.token())
                .andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("LOOKUP_RATE_LIMITED"));
        Agent other = newAgent();
        lookup(c.phone(), other.token()).andExpect(status().isOk());
        // Another agent fetching by id also gets the masked view.
        getWith("/api/v1/customers/" + c.id(), other.token()).andExpect(jsonPath("$.maskedName").exists());
        getWith("/api/v1/customers/" + c.id(), agent.token()).andExpect(jsonPath("$.fullName").value("Sita Devi"));
    }

    @Test
    void biometricKycStoresOnlyTheLastFourAadhaarDigitsAndAuditsIt() throws Exception {
        Agent agent = newAgent();
        Customer c = onboardCustomer(agent);
        String aadhaar = "234567891234";

        postJson("/api/v1/customers/" + c.id() + "/kyc/biometric",
                "{\"aadhaarNumber\":\"%s\",\"biometricSample\":\"MISMATCH\"}".formatted(aadhaar), agent.token())
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("BIOMETRIC_MISMATCH"));
        postJson("/api/v1/customers/" + c.id() + "/kyc/biometric",
                "{\"aadhaarNumber\":\"%s\",\"biometricSample\":\"ZmluZ2VycHJpbnQ=\"}".formatted(aadhaar), agent.token())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kycTier").value("FULL_KYC"))
                .andExpect(jsonPath("$.maskedAadhaar").value("XXXX XXXX 1234"));

        Map<String, Object> row = jdbc.queryForMap("select * from customer_profiles where user_id = ?", c.id());
        assertThat(row.get("aadhaar_last4")).isEqualTo("1234");
        assertThat(row.get("biometric_ref_id").toString()).startsWith("MOCK-AUA-");
        assertThat(row.values()).noneMatch(v -> v != null && v.toString().contains(aadhaar));

        List<String> methods = jdbc.queryForList(
                "select method from kyc_events where customer_id = ? order by created_at", String.class, c.id());
        assertThat(methods).containsExactly("ONBOARDING", "BIOMETRIC");
        assertThatThrownBy(() -> jdbc.update("update kyc_events set method = 'BIOMETRIC' where customer_id = ?", c.id()))
                .hasMessageContaining("append-only");

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/internal/v1/customers/" + c.id() + "/kyc").header("X-Internal-Token", INTERNAL_TOKEN))
                .andExpect(status().isOk()).andExpect(jsonPath("$.kycTier").value("FULL_KYC"));
    }

    @Test
    void invalidInputGetsFieldLevelValidationProblem() throws Exception {
        Agent agent = newAgent();
        postJson("/api/v1/customers", "{\"fullName\":\"X\",\"phone\":\"12345\"}", agent.token())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("phone"));
    }

    @Test
    void customerChangesOwnSmsLanguageAndNotificationServiceSeesIt() throws Exception {
        Agent agent = newAgent();
        Customer c = onboardCustomer(agent);
        postJson("/api/v1/auth/customer/mpin",
                "{\"phone\":\"%s\",\"otp\":\"%s\",\"newMpin\":\"4829\"}".formatted(c.phone(), sms.lastOtp(c.phone())), null)
                .andExpect(status().isNoContent());
        String token = json(postJson("/api/v1/auth/customer/login",
                "{\"phone\":\"%s\",\"mpin\":\"4829\"}".formatted(c.phone()), null), "$.accessToken");
        var get = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/me/preferences");
        var put = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/v1/me/preferences")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON);

        mvc.perform(get.header("Authorization", "Bearer " + token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.preferredLanguage").value("HI"));   // the default
        for (int i = 0; i < 2; i++) {   // a replay from the app's offline queue changes nothing
            mvc.perform(put.header("Authorization", "Bearer " + token).content("{\"preferredLanguage\":\"EN\"}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.preferredLanguage").value("EN"));
        }
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/internal/v1/customers/" + c.id() + "/contact").header("X-Internal-Token", INTERNAL_TOKEN))
                .andExpect(jsonPath("$.preferredLanguage").value("EN"));

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/v1/me/preferences")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .header("Authorization", "Bearer " + token).content("{\"preferredLanguage\":\"FR\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/v1/me/preferences")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .header("Authorization", "Bearer " + agent.token()).content("{\"preferredLanguage\":\"EN\"}"))
                .andExpect(status().isForbidden());   // agents can't change a customer's settings
    }

    @Test
    void contactEndpointGivesNotificationServicePhoneAndLanguage() throws Exception {
        Agent agent = newAgent();
        Customer defaulted = onboardCustomer(agent);   // no language given -> Hindi
        String phoneEn = newPhone();
        String englishId = json(postJson("/api/v1/customers",
                "{\"fullName\":\"Asha Rao\",\"phone\":\"%s\",\"preferredLanguage\":\"EN\"}".formatted(phoneEn),
                agent.token()).andExpect(status().isCreated()).andExpect(jsonPath("$.preferredLanguage").value("EN")), "$.id");

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/internal/v1/customers/" + defaulted.id() + "/contact").header("X-Internal-Token", INTERNAL_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phone").value(defaulted.phone()))
                .andExpect(jsonPath("$.preferredLanguage").value("HI"));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/internal/v1/customers/" + englishId + "/contact").header("X-Internal-Token", INTERNAL_TOKEN))
                .andExpect(jsonPath("$.preferredLanguage").value("EN")).andExpect(jsonPath("$.fullName").value("Asha Rao"));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/internal/v1/customers/" + englishId + "/contact"))
                .andExpect(status().isUnauthorized());   // internal token required
    }
}
