package com.paisamitra.identity.account.lockout;

import com.paisamitra.identity.account.lockout.LoginLockoutPolicy.LockoutDecision;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class LockoutPoliciesTest {

    private static final Instant NOW = Instant.parse("2026-11-29T10:00:00Z");
    private final PasswordLockoutPolicy password = new PasswordLockoutPolicy();
    private final MpinLockoutPolicy mpin = new MpinLockoutPolicy();

    @ParameterizedTest
    @ValueSource(ints = {1, 4, 6, 9})
    void passwordFailuresBetweenMultiplesOfFiveDoNotLock(int failures) {
        assertThat(password.afterFailure(failures, NOW)).isEqualTo(LockoutDecision.NONE);
    }

    @ParameterizedTest
    @ValueSource(ints = {5, 10, 15})
    void everyFifthPasswordFailureLocksFor15Minutes(int failures) {
        assertThat(password.afterFailure(failures, NOW))
                .isEqualTo(new LockoutDecision(NOW.plus(Duration.ofMinutes(15)), false));
    }

    @Test
    void fifthMpinFailureLocksFor30Minutes() {
        assertThat(mpin.afterFailure(5, NOW)).isEqualTo(new LockoutDecision(NOW.plus(Duration.ofMinutes(30)), false));
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 4, 6, 9})
    void otherMpinFailuresBelowTenDoNothing(int failures) {
        assertThat(mpin.afterFailure(failures, NOW)).isEqualTo(LockoutDecision.NONE);
    }

    @ParameterizedTest
    @ValueSource(ints = {10, 11})
    void tenthConsecutiveMpinFailureBlocksTheMpin(int failures) {
        assertThat(mpin.afterFailure(failures, NOW)).isEqualTo(new LockoutDecision(null, true));
    }
}
