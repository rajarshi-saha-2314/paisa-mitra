package com.paisamitra.identity.otp.sender;

import com.paisamitra.identity.privacy.Masking;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Every profile except dev: records THAT an OTP SMS was sent (masked phone) but never its content.
 * Logs are shipped, retained and read by many people; an OTP in a log is a leaked OTP.
 */
@Component
@Profile("!dev")
public class WithheldOtpSender implements OtpSender {

    private static final Logger log = LoggerFactory.getLogger(WithheldOtpSender.class);

    @Override
    public void send(String phone, String message) {
        log.info("OTP SMS for {} (content withheld; real delivery via notification-service from Phase 5)",
                Masking.maskPhone(phone));
    }
}
