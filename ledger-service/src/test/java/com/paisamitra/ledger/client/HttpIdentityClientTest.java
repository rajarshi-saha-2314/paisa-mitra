package com.paisamitra.ledger.client;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import com.paisamitra.ledger.config.LedgerProperties;
import com.paisamitra.ledger.limits.KycTier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** The HTTP contract with identity-service: headers, bodies, and Problem Details mapped back to ErrorCodes. */
class HttpIdentityClientTest {

    private MockRestServiceServer server;
    private HttpIdentityClient client;
    private final UUID customer = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        var props = new LedgerProperties(new LedgerProperties.Identity("http://identity", "secret-token", "iss"),
                new LedgerProperties.Biller("http://biller"),
                new LedgerProperties.Idempotency(Duration.ofSeconds(60), Duration.ofHours(24)),
                new LedgerProperties.OptimisticLock(3));
        client = new HttpIdentityClient(builder, props, JsonMapper.builder().build(), false);
    }

    @Test
    void readsKycWithTheInternalToken() {
        server.expect(requestTo("http://identity/internal/v1/customers/" + customer + "/kyc"))
                .andExpect(header("X-Internal-Token", "secret-token"))
                .andRespond(withSuccess("{\"customerId\":\"%s\",\"kycTier\":\"FULL_KYC\",\"status\":\"ACTIVE\"}"
                        .formatted(customer), MediaType.APPLICATION_JSON));

        var kyc = client.customerKyc(customer);
        assertThat(kyc.kycTier()).isEqualTo(KycTier.FULL_KYC);
        assertThat(kyc.isActive()).isTrue();
    }

    @Test
    void identityOtpErrorsArriveAsTheSameErrorCodeWithExtras() {
        server.expect(requestTo("http://identity/internal/v1/otp/verify"))
                .andExpect(jsonPath("$.referenceId").value("TXN-1"))
                .andExpect(jsonPath("$.amountPaise").value(50000))
                .andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                        .body("{\"status\":422,\"title\":\"Invalid OTP\",\"detail\":\"The OTP is incorrect\","
                                + "\"code\":\"OTP_INVALID\",\"attemptsRemaining\":2}"));

        assertThatThrownBy(() -> client.verifyCashOutOtp(customer, "TXN-1", 50_000, "123456"))
                .isInstanceOfSatisfying(PaisaMitraException.class, e -> {
                    assertThat(e.code()).isEqualTo(ErrorCode.OTP_INVALID);
                    assertThat(e.properties()).containsEntry("attemptsRemaining", 2).doesNotContainKey("status");
                });
    }

    @Test
    void serverErrorsBecomeIdentityUnavailable() {
        server.expect(requestTo("http://identity/internal/v1/otp/send"))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThatThrownBy(() -> client.sendCashOutOtp(customer, "TXN-1", 50_000, UUID.randomUUID()))
                .isInstanceOfSatisfying(PaisaMitraException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.IDENTITY_UNAVAILABLE));
    }
}
