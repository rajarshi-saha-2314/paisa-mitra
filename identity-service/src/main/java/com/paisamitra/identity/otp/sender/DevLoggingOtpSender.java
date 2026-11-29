package com.paisamitra.identity.otp.sender;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * DEV PROFILE ONLY: logs the full SMS, OTP included, so cash-out can be tested locally before
 * notification-service exists. {@code @Profile("dev")} guarantees this bean doesn't exist in any other profile.
 */
@Component
@Profile("dev")
public class DevLoggingOtpSender implements OtpSender {

    private static final Logger log = LoggerFactory.getLogger(DevLoggingOtpSender.class);

    @Override
    public void send(String phone, String message) {
        log.warn("[DEV PROFILE ONLY] SMS to {}: {}", phone, message);
    }
}
