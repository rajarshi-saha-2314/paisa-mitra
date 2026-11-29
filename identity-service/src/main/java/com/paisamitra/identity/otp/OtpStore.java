package com.paisamitra.identity.otp;

import java.time.Duration;

/** Storage for OTP hashes. An interface so {@code OtpService} can be unit-tested without Redis. */
public interface OtpStore {

    /** Stores a new OTP for {@code key}, replacing any previous one, and marks it ISSUED. */
    void save(OtpKey key, String mac, Duration ttl, Duration stateTtl);

    /** Atomically checks {@code candidateMac}, counts a wrong attempt, or consumes the OTP. */
    VerifyOutcome verify(OtpKey key, String candidateMac, int maxAttempts, Duration stateTtl);

    enum Status { VERIFIED, INVALID, ATTEMPTS_EXCEEDED, ALREADY_USED, EXPIRED, NOT_FOUND }

    record VerifyOutcome(Status status, int attemptsRemaining) {
    }
}
