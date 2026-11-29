package com.paisamitra.identity.auth.mpin;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import com.paisamitra.identity.auth.token.RefreshTokenService;
import com.paisamitra.identity.customer.CustomerProfile;
import com.paisamitra.identity.customer.CustomerProfileRepository;
import com.paisamitra.identity.otp.OtpKey;
import com.paisamitra.identity.otp.OtpPurpose;
import com.paisamitra.identity.otp.OtpService;
import com.paisamitra.identity.privacy.Masking;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;

/**
 * Customers set or reset their OWN MPIN, proven by an OTP sent to their phone. The agent is never involved,
 * so an agent can't learn (or pre-set) a customer's MPIN.
 */
@Service
public class CustomerMpinService {

    private static final Logger log = LoggerFactory.getLogger(CustomerMpinService.class);

    private final CustomerProfileRepository customers;
    private final OtpService otpService;
    private final MpinPolicy mpinPolicy;
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokenService refreshTokens;
    private final TransactionTemplate transaction;
    private final Clock clock;

    public CustomerMpinService(CustomerProfileRepository customers, OtpService otpService, MpinPolicy mpinPolicy,
                               PasswordEncoder passwordEncoder, RefreshTokenService refreshTokens,
                               TransactionTemplate transaction, Clock clock) {
        this.customers = customers;
        this.otpService = otpService;
        this.mpinPolicy = mpinPolicy;
        this.passwordEncoder = passwordEncoder;
        this.refreshTokens = refreshTokens;
        this.transaction = transaction;
        this.clock = clock;
    }

    /**
     * Always "succeeds" from the caller's point of view: unknown phones and rate limits are swallowed,
     * so this public endpoint can't be used to find out who is a customer.
     */
    public void requestOtp(String phone) {
        customers.findByAccountLoginId(phone).ifPresent(profile -> {
            try {
                otpService.sendMpinSetupOtp(profile.getUserId());
            } catch (PaisaMitraException e) {
                log.info("MPIN OTP not sent to {}: {}", Masking.maskPhone(phone), e.code());
            }
        });
    }

    public void setMpin(String phone, String otp, String newMpin) {
        // 1. Policy first: a weak MPIN shouldn't burn the customer's OTP.
        mpinPolicy.validate(newMpin, phone);

        // 2. Unknown phone looks exactly like "no OTP issued".
        CustomerProfile profile = customers.findByAccountLoginId(phone)
                .orElseThrow(() -> new PaisaMitraException(ErrorCode.OTP_NOT_FOUND,
                        "No OTP was issued for this request"));

        // 3. Consume the OTP (atomic in Redis): throws the precise OTP error on failure.
        otpService.verify(new OtpKey(OtpPurpose.MPIN_SETUP, profile.getUserId(), OtpService.MPIN_REFERENCE),
                0L, otp);

        // 4. Store the new MPIN, re-activate it, and clear any lock or block.
        String hash = passwordEncoder.encode(newMpin);
        transaction.executeWithoutResult(status -> {
            CustomerProfile fresh = customers.findWithAccountByUserId(profile.getUserId()).orElseThrow();
            fresh.getAccount().changeCredential(hash);
            fresh.activateMpin(clock.instant());
        });

        // 5. Sign out every existing session: whoever had the old MPIN shouldn't stay logged in.
        refreshTokens.revokeAllForUser(profile.getUserId());
    }
}
