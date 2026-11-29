package com.paisamitra.ledger.it;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import com.paisamitra.ledger.client.IdentityClient;
import com.paisamitra.ledger.limits.KycTier;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * In-memory stand-in for identity-service in ledger ITs. Mirrors identity's OTP contract (bound to
 * customer + reference + amount, 3 attempts, single use); the real implementation is covered by identity's OtpFlowIT.
 */
public class FakeIdentityClient implements IdentityClient {

    private final Map<UUID, KycTier> tiers = new ConcurrentHashMap<>();
    private final Map<String, Otp> otps = new ConcurrentHashMap<>();

    private static final class Otp {
        final String code;
        final long amountPaise;
        int attempts;
        boolean used;

        Otp(String code, long amountPaise) {
            this.code = code;
            this.amountPaise = amountPaise;
        }
    }

    public void setTier(UUID customerId, KycTier tier) {
        tiers.put(customerId, tier);
    }

    public String otpFor(UUID customerId, String reference) {
        return otps.get(customerId + "|" + reference).code;
    }

    @Override
    public CustomerKyc customerKyc(UUID customerId) {
        return new CustomerKyc(customerId, tiers.getOrDefault(customerId, KycTier.FULL_KYC), "ACTIVE");
    }

    @Override
    public void sendCashOutOtp(UUID customerId, String reference, long amountPaise, UUID agentId) {
        otps.put(customerId + "|" + reference,
                new Otp("%06d".formatted(ThreadLocalRandom.current().nextInt(1_000_000)), amountPaise));
    }

    @Override
    public void verifyCashOutOtp(UUID customerId, String reference, long amountPaise, String otp) {
        Otp stored = otps.get(customerId + "|" + reference);
        if (stored == null) {
            throw new PaisaMitraException(ErrorCode.OTP_NOT_FOUND, "No OTP");
        }
        synchronized (stored) {
            if (stored.used) {
                throw new PaisaMitraException(ErrorCode.OTP_ALREADY_USED, "Used");
            }
            if (stored.attempts >= 3) {
                throw new PaisaMitraException(ErrorCode.OTP_ATTEMPTS_EXCEEDED, "Locked");
            }
            if (stored.code.equals(otp) && stored.amountPaise == amountPaise) {
                stored.used = true;
                return;
            }
            stored.attempts++;
            if (stored.attempts >= 3) {
                throw new PaisaMitraException(ErrorCode.OTP_ATTEMPTS_EXCEEDED, "Locked");
            }
            throw new PaisaMitraException(ErrorCode.OTP_INVALID, "Wrong",
                    Map.of("attemptsRemaining", 3 - stored.attempts));
        }
    }
}
