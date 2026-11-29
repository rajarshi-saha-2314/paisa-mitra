package com.paisamitra.identity.auth;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import com.paisamitra.common.security.Role;
import com.paisamitra.identity.account.UserAccount;
import com.paisamitra.identity.account.UserAccountRepository;
import com.paisamitra.identity.account.lockout.LoginLockoutPolicy.LockoutDecision;
import com.paisamitra.identity.account.lockout.MpinLockoutPolicy;
import com.paisamitra.identity.account.lockout.PasswordLockoutPolicy;
import com.paisamitra.identity.auth.token.TokenService;
import com.paisamitra.identity.customer.CustomerProfile;
import com.paisamitra.identity.customer.CustomerProfileRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-29T10:00:00Z");

    @Mock UserAccountRepository accounts;
    @Mock CustomerProfileRepository customers;
    @Mock PasswordEncoder encoder;
    @Mock LoginAttemptService attempts;
    @Mock TokenService tokens;

    private final PasswordLockoutPolicy passwordPolicy = new PasswordLockoutPolicy();
    private final MpinLockoutPolicy mpinPolicy = new MpinLockoutPolicy();
    private AuthService auth;

    @BeforeEach
    void setUp() {
        when(encoder.encode(anyString())).thenReturn("dummy-hash");
        auth = new AuthService(accounts, customers, encoder, attempts, passwordPolicy, mpinPolicy, tokens,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static UserAccount agent() {
        return UserAccount.newStaffOrAgent("+919876543210", "real-hash", Role.AGENT, "Ramesh", "+919876543210");
    }

    private static void assertCode(Runnable call, ErrorCode code) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(PaisaMitraException.class,
                e -> assertThat(e.code()).isEqualTo(code));
    }

    @Test
    void unknownLoginRunsDummyHashCompareSoTimingMatchesAWrongPassword() {
        when(accounts.findByLoginId("nobody")).thenReturn(Optional.empty());
        assertCode(() -> auth.loginWithPassword("nobody", "pw"), ErrorCode.INVALID_CREDENTIALS);
        verify(encoder).matches("pw", "dummy-hash");
    }

    @Test
    void customerAccountsAreUnknownToPasswordLogin() {
        UserAccount customer = UserAccount.newCustomer("+919812345678", "Sita");
        customer.changeCredential("mpin-hash");
        when(accounts.findByLoginId(customer.getLoginId())).thenReturn(Optional.of(customer));
        assertCode(() -> auth.loginWithPassword(customer.getLoginId(), "4829"), ErrorCode.INVALID_CREDENTIALS);
        verify(encoder).matches("4829", "dummy-hash");
        verify(encoder, never()).matches("4829", "mpin-hash");
    }

    @Test
    void lockedAccountIsRefusedWithoutEvaluatingThePassword() {
        UserAccount a = agent();
        a.lockUntil(NOW.plusSeconds(60));
        when(accounts.findByLoginId(a.getLoginId())).thenReturn(Optional.of(a));
        assertCode(() -> auth.loginWithPassword(a.getLoginId(), "correct"), ErrorCode.ACCOUNT_LOCKED);
        verify(encoder, never()).matches(anyString(), eq("real-hash"));
    }

    @Test
    void wrongPasswordIsRecordedAndTheFifthLocks() {
        UserAccount a = agent();
        when(accounts.findByLoginId(a.getLoginId())).thenReturn(Optional.of(a));
        when(encoder.matches("bad", "real-hash")).thenReturn(false);

        when(attempts.recordFailure(a.getId(), passwordPolicy)).thenReturn(LockoutDecision.NONE);
        assertCode(() -> auth.loginWithPassword(a.getLoginId(), "bad"), ErrorCode.INVALID_CREDENTIALS);

        when(attempts.recordFailure(a.getId(), passwordPolicy)).thenReturn(new LockoutDecision(NOW.plusSeconds(900), false));
        assertCode(() -> auth.loginWithPassword(a.getLoginId(), "bad"), ErrorCode.ACCOUNT_LOCKED);
    }

    @Test
    void suspensionIsRevealedOnlyAfterACorrectPassword() {
        UserAccount a = agent();
        a.suspend();
        when(accounts.findByLoginId(a.getLoginId())).thenReturn(Optional.of(a));
        when(encoder.matches("good", "real-hash")).thenReturn(true);
        assertCode(() -> auth.loginWithPassword(a.getLoginId(), "good"), ErrorCode.ACCOUNT_SUSPENDED);
    }

    @Test
    void successfulLoginIssuesTokensAndResetsPriorFailures() {
        UserAccount a = agent();
        a.recordFailedLogin();
        when(accounts.findByLoginId(a.getLoginId())).thenReturn(Optional.of(a));
        when(encoder.matches("good", "real-hash")).thenReturn(true);
        auth.loginWithPassword(a.getLoginId(), "good");
        verify(attempts).recordSuccess(a.getId());
        verify(tokens).issueFor(a);
    }

    @Test
    void blockedMpinIsRefusedWithoutComparing() {
        CustomerProfile profile = customerWithMpin();
        profile.blockMpin();
        when(customers.findByAccountLoginId("+919812345678")).thenReturn(Optional.of(profile));
        assertCode(() -> auth.loginWithMpin("+919812345678", "4829"), ErrorCode.MPIN_BLOCKED);
        verify(encoder, never()).matches(anyString(), eq("mpin-hash"));
    }

    @Test
    void customerWithoutMpinGetsGenericFailureAfterDummyCompare() {
        CustomerProfile profile = new CustomerProfile(UserAccount.newCustomer("+919812345678", "Sita"), UUID.randomUUID());
        when(customers.findByAccountLoginId("+919812345678")).thenReturn(Optional.of(profile));
        assertCode(() -> auth.loginWithMpin("+919812345678", "4829"), ErrorCode.INVALID_CREDENTIALS);
        verify(encoder).matches("4829", "dummy-hash");
    }

    @Test
    void tenthWrongMpinBlocks() {
        CustomerProfile profile = customerWithMpin();
        when(customers.findByAccountLoginId("+919812345678")).thenReturn(Optional.of(profile));
        when(encoder.matches("1111", "mpin-hash")).thenReturn(false);
        when(attempts.recordFailure(any(), eq(mpinPolicy))).thenReturn(new LockoutDecision(null, true));
        assertCode(() -> auth.loginWithMpin("+919812345678", "1111"), ErrorCode.MPIN_BLOCKED);
    }

    private static CustomerProfile customerWithMpin() {
        UserAccount account = UserAccount.newCustomer("+919812345678", "Sita");
        account.changeCredential("mpin-hash");
        CustomerProfile profile = new CustomerProfile(account, UUID.randomUUID());
        profile.activateMpin(NOW);
        return profile;
    }
}
