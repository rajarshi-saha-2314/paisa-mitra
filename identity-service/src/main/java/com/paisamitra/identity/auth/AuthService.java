package com.paisamitra.identity.auth;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import com.paisamitra.common.security.Role;
import com.paisamitra.identity.account.AccountStatus;
import com.paisamitra.identity.account.UserAccount;
import com.paisamitra.identity.account.UserAccountRepository;
import com.paisamitra.identity.account.lockout.LoginLockoutPolicy;
import com.paisamitra.identity.account.lockout.LoginLockoutPolicy.LockoutDecision;
import com.paisamitra.identity.account.lockout.MpinLockoutPolicy;
import com.paisamitra.identity.account.lockout.PasswordLockoutPolicy;
import com.paisamitra.identity.auth.token.TokenResponse;
import com.paisamitra.identity.auth.token.TokenService;
import com.paisamitra.identity.customer.CustomerProfile;
import com.paisamitra.identity.customer.CustomerProfileRepository;
import com.paisamitra.identity.customer.MpinStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Password login (agents/staff) and MPIN login (customers).
 *
 * <p>Order of checks, and why:
 * <ol>
 *   <li>Unknown user / no credential: run a DUMMY BCrypt compare, then 401. Without it an unknown login ID
 *       answers in ~1 ms but a real one takes ~80 ms of BCrypt, and that timing difference reveals which accounts exist.</li>
 *   <li>Locked / MPIN blocked: refuse BEFORE comparing, so guesses made while locked are never even evaluated.</li>
 *   <li>Compare. On failure record it (own transaction) and apply the lockout policy.</li>
 *   <li>Suspended is reported only AFTER a correct credential, so it doesn't leak to guessers.</li>
 * </ol>
 */
@Service
public class AuthService {

    private final UserAccountRepository accounts;
    private final CustomerProfileRepository customers;
    private final PasswordEncoder passwordEncoder;
    private final LoginAttemptService loginAttempts;
    private final PasswordLockoutPolicy passwordPolicy;
    private final MpinLockoutPolicy mpinPolicy;
    private final TokenService tokens;
    private final Clock clock;

    /** Hash of a random value nobody knows: comparing against it costs the same as a real check. */
    private final String dummyHash;

    public AuthService(UserAccountRepository accounts, CustomerProfileRepository customers,
                       PasswordEncoder passwordEncoder, LoginAttemptService loginAttempts,
                       PasswordLockoutPolicy passwordPolicy, MpinLockoutPolicy mpinPolicy, TokenService tokens,
                       Clock clock) {
        this.accounts = accounts;
        this.customers = customers;
        this.passwordEncoder = passwordEncoder;
        this.loginAttempts = loginAttempts;
        this.passwordPolicy = passwordPolicy;
        this.mpinPolicy = mpinPolicy;
        this.tokens = tokens;
        this.clock = clock;
        this.dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    /** Agents, OPS, ADMIN. Customer accounts are treated as unknown here (they use MPIN login). */
    public TokenResponse loginWithPassword(String loginId, String password) {
        UserAccount account = accounts.findByLoginId(loginId)
                .filter(a -> a.getRole() != Role.CUSTOMER)
                .orElse(null);
        return tokens.issueFor(authenticate(account, password, passwordPolicy, null));
    }

    /** Customers on the mobile app: phone + MPIN. */
    public TokenResponse loginWithMpin(String phone, String mpin) {
        CustomerProfile profile = customers.findByAccountLoginId(phone).orElse(null);
        UserAccount account = profile == null ? null : profile.getAccount();
        MpinStatus mpinStatus = profile == null ? null : profile.getMpinStatus();
        return tokens.issueFor(authenticate(account, mpin, mpinPolicy, mpinStatus));
    }

    private UserAccount authenticate(UserAccount account, String rawCredential, LoginLockoutPolicy policy,
                                     MpinStatus mpinStatus) {
        if (account == null || account.getPasswordHash() == null) {
            passwordEncoder.matches(rawCredential, dummyHash);   // equalise timing; result deliberately ignored
            throw invalidCredentials();
        }

        Instant now = clock.instant();
        if (account.isLockedAt(now)) {
            throw locked(account.getLockedUntil());
        }
        if (mpinStatus == MpinStatus.BLOCKED) {
            throw mpinBlocked();
        }

        if (!passwordEncoder.matches(rawCredential, account.getPasswordHash())) {
            LockoutDecision decision = loginAttempts.recordFailure(account.getId(), policy);
            if (decision.blockCredential()) {
                throw mpinBlocked();
            }
            if (decision.locks()) {
                throw locked(decision.lockedUntil());
            }
            throw invalidCredentials();
        }

        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw new PaisaMitraException(ErrorCode.ACCOUNT_SUSPENDED, "This account is suspended");
        }
        if (account.getFailedLoginCount() > 0 || account.getLockedUntil() != null) {
            loginAttempts.recordSuccess(account.getId());
        }
        return account;
    }

    private static PaisaMitraException invalidCredentials() {
        return new PaisaMitraException(ErrorCode.INVALID_CREDENTIALS, "Invalid login ID or password");
    }

    private static PaisaMitraException locked(Instant until) {
        return new PaisaMitraException(ErrorCode.ACCOUNT_LOCKED,
                "Too many failed attempts. Try again later.", Map.of("lockedUntil", until.toString()));
    }

    private static PaisaMitraException mpinBlocked() {
        return new PaisaMitraException(ErrorCode.MPIN_BLOCKED,
                "MPIN blocked after too many wrong attempts. Reset it with an OTP.");
    }
}
