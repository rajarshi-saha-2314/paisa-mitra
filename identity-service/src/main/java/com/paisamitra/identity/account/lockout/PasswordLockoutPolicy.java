package com.paisamitra.identity.account.lockout;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/** Agents / OPS / ADMIN: every 5th consecutive failure locks the account for 15 minutes. */
@Component
public class PasswordLockoutPolicy implements LoginLockoutPolicy {

    static final int FAILURES_PER_LOCK = 5;
    static final Duration LOCK_DURATION = Duration.ofMinutes(15);

    @Override
    public LockoutDecision afterFailure(int consecutiveFailures, Instant now) {
        if (consecutiveFailures > 0 && consecutiveFailures % FAILURES_PER_LOCK == 0) {
            return new LockoutDecision(now.plus(LOCK_DURATION), false);
        }
        return LockoutDecision.NONE;
    }
}
