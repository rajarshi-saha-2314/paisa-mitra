package com.paisamitra.identity.otp.sender;

/**
 * Delivers an OTP message to a phone. Phase 1 has logging implementations only; Phase 5 adds real delivery
 * through SNS -> notification-service.
 */
public interface OtpSender {

    void send(String phone, String message);
}
