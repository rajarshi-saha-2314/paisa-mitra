package com.paisamitra.ledger.client;

import com.paisamitra.ledger.limits.KycTier;

import java.util.UUID;

/**
 * What ledger needs from identity-service. An interface so integration tests can swap in a fake, and so the
 * HTTP details (timeouts, error mapping) live in exactly one class.
 */
public interface IdentityClient {

    CustomerKyc customerKyc(UUID customerId);

    void sendCashOutOtp(UUID customerId, String reference, long amountPaise, UUID agentId);

    /** Returns normally if the OTP is valid (and consumed); otherwise throws identity's exact OTP error. */
    void verifyCashOutOtp(UUID customerId, String reference, long amountPaise, String otp);

    record CustomerKyc(UUID customerId, KycTier kycTier, String status) {
        public boolean isActive() {
            return "ACTIVE".equals(status);
        }
    }
}
