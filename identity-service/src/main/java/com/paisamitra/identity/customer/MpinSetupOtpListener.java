package com.paisamitra.identity.customer;

import com.paisamitra.common.error.PaisaMitraException;
import com.paisamitra.identity.otp.OtpService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Sends the new customer their MPIN-setup OTP, but only AFTER the onboarding transaction commits.
 * If the insert rolled back, no SMS goes out for a customer who doesn't exist.
 * If sending fails, the customer still exists and can request an OTP from the app.
 */
@Component
public class MpinSetupOtpListener {

    private static final Logger log = LoggerFactory.getLogger(MpinSetupOtpListener.class);

    private final OtpService otpService;

    public MpinSetupOtpListener(OtpService otpService) {
        this.otpService = otpService;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCustomerOnboarded(CustomerOnboardedEvent event) {
        try {
            otpService.sendMpinSetupOtp(event.customerId());
        } catch (PaisaMitraException e) {
            log.warn("MPIN setup OTP not sent for customer {}: {}", event.customerId(), e.code());
        }
    }
}
