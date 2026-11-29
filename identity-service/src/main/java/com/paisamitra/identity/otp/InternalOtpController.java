package com.paisamitra.identity.otp;

import com.paisamitra.identity.otp.OtpService.OtpIssued;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

/**
 * Cash-out consent OTPs, called by ledger-service only (X-Internal-Token, never routed by the gateway).
 * Ledger owns the transaction, so the referenceId and amount bound into the OTP are authoritative.
 */
@RestController
@RequestMapping("/internal/v1/otp")
public class InternalOtpController {

    private final OtpService otpService;

    public InternalOtpController(OtpService otpService) {
        this.otpService = otpService;
    }

    @PostMapping("/send")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public OtpIssued send(@Valid @RequestBody SendCashOutOtpRequest request) {
        return otpService.sendCashOutOtp(request.customerId(), request.referenceId(), request.amountPaise(),
                request.agentId());
    }

    @PostMapping("/verify")
    public Map<String, Boolean> verify(@Valid @RequestBody VerifyCashOutOtpRequest request) {
        otpService.verify(new OtpKey(OtpPurpose.CASH_OUT, request.customerId(), request.referenceId()),
                request.amountPaise(), request.otp());
        return Map.of("verified", true);
    }

    /** Only CASH_OUT is accepted here; MPIN OTPs go through the customer's own public flow. */
    public record SendCashOutOtpRequest(
            @NotNull UUID customerId,
            @NotNull @Pattern(regexp = "CASH_OUT", message = "only CASH_OUT is supported") String purpose,
            @NotBlank @Size(max = 64) @Pattern(regexp = "[A-Za-z0-9_-]+") String referenceId,
            @Positive long amountPaise,
            @NotNull UUID agentId) {
    }

    public record VerifyCashOutOtpRequest(
            @NotNull UUID customerId,
            @NotNull @Pattern(regexp = "CASH_OUT", message = "only CASH_OUT is supported") String purpose,
            @NotBlank @Size(max = 64) @Pattern(regexp = "[A-Za-z0-9_-]+") String referenceId,
            @Positive long amountPaise,
            @NotBlank @Pattern(regexp = "\\d{6}", message = "must be 6 digits") String otp) {

        @Override
        public String toString() {   // never let the OTP reach a log via toString()
            return "VerifyCashOutOtpRequest[customerId=" + customerId + ", referenceId=" + referenceId
                    + ", amountPaise=" + amountPaise + ", otp=******]";
        }
    }
}
