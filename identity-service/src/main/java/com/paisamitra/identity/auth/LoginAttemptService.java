package com.paisamitra.identity.auth;

import com.paisamitra.identity.account.UserAccount;
import com.paisamitra.identity.account.UserAccountRepository;
import com.paisamitra.identity.account.lockout.LoginLockoutPolicy;
import com.paisamitra.identity.account.lockout.LoginLockoutPolicy.LockoutDecision;
import com.paisamitra.identity.customer.CustomerProfile;
import com.paisamitra.identity.customer.CustomerProfileRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

/**
 * Records login outcomes in their OWN transaction (a separate bean, so @Transactional really applies).
 * This matters: the login request then fails with an exception, and if the failure counter were in that
 * request's transaction, the rollback would erase it and lockout would never trigger.
 */
@Service
public class LoginAttemptService {

    private final UserAccountRepository accounts;
    private final CustomerProfileRepository customers;
    private final Clock clock;

    public LoginAttemptService(UserAccountRepository accounts, CustomerProfileRepository customers, Clock clock) {
        this.accounts = accounts;
        this.customers = customers;
        this.clock = clock;
    }

    @Transactional
    public LockoutDecision recordFailure(UUID userId, LoginLockoutPolicy policy) {
        UserAccount account = accounts.findByIdForUpdate(userId).orElseThrow();   // row lock: no lost increments
        int consecutiveFailures = account.recordFailedLogin();
        LockoutDecision decision = policy.afterFailure(consecutiveFailures, clock.instant());
        if (decision.locks()) {
            account.lockUntil(decision.lockedUntil());
        }
        if (decision.blockCredential()) {
            customers.findById(userId).ifPresent(CustomerProfile::blockMpin);
        }
        return decision;
    }

    @Transactional
    public void recordSuccess(UUID userId) {
        accounts.findByIdForUpdate(userId).ifPresent(UserAccount::clearFailedLogins);
    }
}
