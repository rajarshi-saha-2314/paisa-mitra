package com.paisamitra.identity.customer;

import com.paisamitra.identity.account.AccountStatus;
import com.paisamitra.identity.privacy.Masking;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/** Request/response bodies for /api/v1/customers. */
public final class CustomerDtos {

    private CustomerDtos() {
    }

    /** No MPIN here on purpose: the customer sets it themselves via OTP, out of the agent's sight. */
    public record OnboardCustomerRequest(
            @NotBlank @Size(max = 120) String fullName,
            @NotBlank @Pattern(regexp = "^\\+91[6-9][0-9]{9}$",
                    message = "must be a valid Indian mobile number (+91XXXXXXXXXX)") String phone,
            Language preferredLanguage) {   // optional, default HI: language of the customer's SMS receipts
    }

    public record BiometricKycRequest(
            // Aadhaar numbers are 12 digits and never start with 0 or 1.
            @NotBlank @Pattern(regexp = "^[2-9][0-9]{11}$", message = "must be a 12-digit Aadhaar number")
            String aadhaarNumber,
            @NotBlank @Size(max = 20_000) String biometricSample) {

        /** Keeps the full Aadhaar number (and biometric data) out of logs, exceptions and debuggers' toString. */
        @Override
        public String toString() {
            return "BiometricKycRequest[aadhaarNumber=" + Masking.maskAadhaar(last4()) + ", biometricSample=***]";
        }

        /** The ONLY part of the Aadhaar number that may be persisted. */
        public String last4() {
            return aadhaarNumber == null || aadhaarNumber.length() < 4
                    ? null : aadhaarNumber.substring(aadhaarNumber.length() - 4);
        }
    }

    /** What a caller sees about a customer: full details, or a masked view (sealed: exactly these two). */
    public sealed interface CustomerView permits CustomerResponse, MaskedCustomerResponse {
    }

    public record CustomerResponse(
            UUID id,
            String fullName,
            String phone,
            KycTier kycTier,
            String maskedAadhaar,
            MpinStatus mpinStatus,
            Language preferredLanguage,
            UUID onboardedByAgentId,
            AccountStatus status,
            Instant createdAt) implements CustomerView {
    }

    /** For counter lookups and agents who didn't onboard the customer: enough to confirm identity, no more. */
    public record MaskedCustomerResponse(
            UUID id,
            String maskedName,
            String maskedPhone,
            KycTier kycTier,
            String maskedAadhaar,
            AccountStatus status) implements CustomerView {

        public static MaskedCustomerResponse of(CustomerProfile profile) {
            return new MaskedCustomerResponse(profile.getUserId(),
                    Masking.maskName(profile.getAccount().getFullName()),
                    Masking.maskPhone(profile.getAccount().getPhone()),
                    profile.getKycTier(),
                    Masking.maskAadhaar(profile.getAadhaarLast4()),
                    profile.getAccount().getStatus());
        }
    }

    /** Internal view for notification-service: where and in which language to send a receipt. */
    public record CustomerContactResponse(UUID customerId, String phone, String fullName, Language preferredLanguage) {
    }

    /** Internal view for ledger-service limit checks (Phase 2). */
    public record CustomerKycResponse(UUID customerId, KycTier kycTier, AccountStatus status) {
    }
}
