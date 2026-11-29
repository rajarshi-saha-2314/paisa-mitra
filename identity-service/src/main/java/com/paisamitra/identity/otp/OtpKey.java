package com.paisamitra.identity.otp;

import java.util.UUID;

/**
 * Identifies one OTP: who it's for, what it's for, and which transaction.
 * Two cash-outs for the same customer therefore never share (or overwrite) each other's OTP.
 */
public record OtpKey(OtpPurpose purpose, UUID customerId, String referenceId) {

    /** Redis hash holding the OTP's HMAC and wrong-attempt counter (TTL = OTP lifetime, 5 min). */
    public String redisKey() {
        return "otp:" + purpose + ":" + customerId + ":" + referenceId;
    }

    /**
     * Longer-lived marker (ISSUED / USED / LOCKED) that outlives the OTP itself, so verify can tell
     * "expired" from "already used" from "never issued".
     */
    public String stateKey() {
        return redisKey() + ":state";
    }
}
