package com.paisamitra.identity.account.lockout;

import java.time.Instant;

/**
 * Strategy pattern: what happens after the Nth consecutive failed login.
 * Passwords and MPINs get different policies ({@link PasswordLockoutPolicy}, {@link MpinLockoutPolicy})
 * because a 4-digit MPIN has only 10,000 combinations and must be guarded much harder.
 */
public interface LoginLockoutPolicy {

    LockoutDecision afterFailure(int consecutiveFailures, Instant now);

    /**
     * @param lockedUntil      lock the account until this instant (null = no new lock)
     * @param blockCredential  disable the credential entirely until it is reset (MPIN only)
     */
    record LockoutDecision(Instant lockedUntil, boolean blockCredential) {
        public static final LockoutDecision NONE = new LockoutDecision(null, false);

        public boolean locks() {
            return lockedUntil != null;
        }
    }
}
