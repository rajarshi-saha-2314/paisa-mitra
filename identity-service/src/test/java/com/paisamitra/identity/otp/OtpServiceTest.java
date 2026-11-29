package com.paisamitra.identity.otp;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import com.paisamitra.common.security.Role;
import com.paisamitra.identity.TestProperties;
import com.paisamitra.identity.account.UserAccount;
import com.paisamitra.identity.account.UserAccountRepository;
import com.paisamitra.identity.agent.AgentProfile;
import com.paisamitra.identity.agent.AgentProfileRepository;
import com.paisamitra.identity.config.IdentityProperties;
import com.paisamitra.identity.otp.OtpStore.Status;
import com.paisamitra.identity.otp.OtpStore.VerifyOutcome;
import com.paisamitra.identity.otp.sender.OtpSender;
import com.paisamitra.identity.ratelimit.RedisRateLimiter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OtpServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-29T10:00:00Z");
    private static final String OTP = "482913";

    @Mock OtpStore store;
    @Mock OtpSender sender;
    @Mock OtpCodeGenerator generator;
    @Mock RedisRateLimiter rateLimiter;
    @Mock UserAccountRepository accounts;
    @Mock AgentProfileRepository agents;

    private final IdentityProperties props = TestProperties.defaults();
    private final OtpHasher hasher = new OtpHasher(props);
    private OtpService service;
    private UserAccount customer;
    private AgentProfile agent;

    @BeforeEach
    void setUp() {
        service = new OtpService(store, hasher, generator, sender, rateLimiter, accounts, agents, props,
                Clock.fixed(NOW, ZoneOffset.UTC));
        customer = UserAccount.newCustomer("+919812345678", "Sita Devi");
        agent = new AgentProfile(UserAccount.newStaffOrAgent("+919876543210", "hash", Role.AGENT, "Ramesh", "+919876543210"),
                "AG000001", "Ramesh Kirana Store", "841301", "Saran", "Bihar");
        lenient().when(accounts.findById(customer.getId())).thenReturn(Optional.of(customer));
        lenient().when(generator.next()).thenReturn(OTP);
        lenient().when(rateLimiter.tryStartCooldown(anyString(), any())).thenReturn(true);
        lenient().when(rateLimiter.tryAcquire(anyString(), anyInt(), any())).thenReturn(true);
    }

    @Test
    void cashOutOtpIsStoredOnlyAsHmacAndSmsStatesAmountAndAgent() {
        UUID agentId = UUID.randomUUID();
        when(agents.findById(agentId)).thenReturn(Optional.of(agent));
        OtpKey key = new OtpKey(OtpPurpose.CASH_OUT, customer.getId(), "TXN-1");

        OtpService.OtpIssued issued = service.sendCashOutOtp(customer.getId(), "TXN-1", 50_000, agentId);

        ArgumentCaptor<String> mac = ArgumentCaptor.forClass(String.class);
        verify(store).save(eq(key), mac.capture(), eq(Duration.ofMinutes(5)), eq(Duration.ofHours(1)));
        assertThat(mac.getValue()).isNotEqualTo(OTP).isEqualTo(hasher.mac(key, 50_000, OTP));
        ArgumentCaptor<String> sms = ArgumentCaptor.forClass(String.class);
        verify(sender).send(eq("+919812345678"), sms.capture());
        assertThat(sms.getValue()).contains(OTP, "Rs 500.00", "AG000001", "Ramesh Kirana Store");
        assertThat(issued.expiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(5)));
        assertThat(issued.resendAvailableAt()).isEqualTo(NOW.plusSeconds(30));
    }

    @Test
    void hmacBindsAmountAndReference() {
        OtpKey txn1 = new OtpKey(OtpPurpose.CASH_OUT, customer.getId(), "TXN-1");
        OtpKey txn2 = new OtpKey(OtpPurpose.CASH_OUT, customer.getId(), "TXN-2");
        assertThat(hasher.mac(txn1, 50_000, OTP))
                .isNotEqualTo(hasher.mac(txn1, 500_000, OTP))
                .isNotEqualTo(hasher.mac(txn2, 50_000, OTP));
    }

    @Test
    void resendWithin30SecondsIsRejectedBeforeAnythingIsStoredOrSent() {
        when(rateLimiter.tryStartCooldown(startsWith("otp:cooldown:"), eq(Duration.ofSeconds(30)))).thenReturn(false);
        assertThatThrownBy(() -> service.sendMpinSetupOtp(customer.getId())).isInstanceOfSatisfying(
                PaisaMitraException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.OTP_RESEND_TOO_SOON));
        verifyNoInteractions(store, sender);
    }

    @Test
    void moreThanThreeSendsPerWindowAreRejected() {
        when(rateLimiter.tryAcquire(startsWith("otp:sends:"), eq(3), eq(Duration.ofMinutes(15)))).thenReturn(false);
        assertThatThrownBy(() -> service.sendMpinSetupOtp(customer.getId())).isInstanceOfSatisfying(
                PaisaMitraException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.OTP_RATE_LIMITED));
        verifyNoInteractions(store, sender);
    }

    @Test
    void onlyCustomersCanReceiveOtps() {
        UserAccount agentAccount = agent.getAccount();
        when(accounts.findById(agentAccount.getId())).thenReturn(Optional.of(agentAccount));
        assertThatThrownBy(() -> service.sendMpinSetupOtp(agentAccount.getId())).isInstanceOfSatisfying(
                PaisaMitraException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.CUSTOMER_NOT_FOUND));
    }

    @Test
    void verifyHashesThePresentedAmount() {
        OtpKey key = new OtpKey(OtpPurpose.CASH_OUT, customer.getId(), "TXN-1");
        when(store.verify(any(), anyString(), anyInt(), any())).thenReturn(new VerifyOutcome(Status.VERIFIED, 0));
        service.verify(key, 999_999, OTP);
        verify(store).verify(key, hasher.mac(key, 999_999, OTP), 3, Duration.ofHours(1));
    }

    @ParameterizedTest
    @CsvSource({"INVALID, OTP_INVALID", "ATTEMPTS_EXCEEDED, OTP_ATTEMPTS_EXCEEDED", "ALREADY_USED, OTP_ALREADY_USED",
            "EXPIRED, OTP_EXPIRED", "NOT_FOUND, OTP_NOT_FOUND"})
    void eachStoreOutcomeMapsToItsOwnError(Status status, ErrorCode expected) {
        when(store.verify(any(), anyString(), anyInt(), any())).thenReturn(new VerifyOutcome(status, 2));
        OtpKey key = new OtpKey(OtpPurpose.CASH_OUT, customer.getId(), "TXN-1");
        assertThatThrownBy(() -> service.verify(key, 50_000, OTP)).isInstanceOfSatisfying(PaisaMitraException.class, e -> {
            assertThat(e.code()).isEqualTo(expected);
            if (status == Status.INVALID) {
                assertThat(e.properties()).containsEntry("attemptsRemaining", 2);
            }
        });
    }
}
