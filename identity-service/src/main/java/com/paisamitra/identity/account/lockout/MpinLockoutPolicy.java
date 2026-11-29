package com.paisamitra.identity.account.lockout;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/**
 * Customers (MPIN): 5 consecutive failures lock for 30 minutes; 10 consecutive failures BLOCK the MPIN until
 * the customer resets it with an OTP sent to their own phone.
 *
 * <p>Why block rather than keep locking: with plain timed locks an attacker still gets ~5 guesses per
 * 30 minutes forever, i.e. all 10,000 four-digit MPINs within weeks. Blocking caps the total at 10 guesses
 * (a 0.1% chance), and only the real phone owner can unblock.
 */
@Component
public class MpinLockoutPolicy implements LoginLockoutPolicy {

    static final int FAILURES_TO_LOCK = 5;
    static final int FAILURES_TO_BLOCK = 10;
    static final Duration LOCK_DURATION = Duration.ofMinutes(30);

    @Override
    public LockoutDecision afterFailure(int consecutiveFailures, Instant now) {
        if (consecutiveFailures >= FAILURES_TO_BLOCK) {
            return new LockoutDecision(null, true);
        }
        if (consecutiveFailures == FAILURES_TO_LOCK) {
            return new LockoutDecision(now.plus(LOCK_DURATION), false);
        }
        return LockoutDecision.NONE;
    }
}
