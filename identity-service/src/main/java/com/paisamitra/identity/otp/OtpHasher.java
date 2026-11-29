package com.paisamitra.identity.otp;

import com.paisamitra.identity.config.IdentityProperties;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;

/**
 * Hashes OTPs before they touch Redis.
 *
 * <p>HMAC (keyed), not a plain SHA-256: there are only 1,000,000 six-digit OTPs, so anyone who could read
 * Redis could brute-force a plain hash instantly. Without the server-side key, the HMAC reveals nothing.
 *
 * <p>The amount and reference are part of the MAC input: an OTP issued for Rs 500 on TXN-1 produces a different
 * MAC than the same digits presented for Rs 5,000 or TXN-2, so it simply doesn't verify.
 */
@Component
public class OtpHasher {

    private static final String ALGORITHM = "HmacSHA256";

    private final SecretKeySpec key;

    public OtpHasher(IdentityProperties props) {
        this.key = new SecretKeySpec(props.otp().hmacSecret().getBytes(StandardCharsets.UTF_8), ALGORITHM);
    }

    public String mac(OtpKey otpKey, long amountPaise, String otp) {
        String input = otpKey.purpose() + "|" + otpKey.customerId() + "|" + otpKey.referenceId()
                + "|" + amountPaise + "|" + otp;
        try {
            Mac mac = Mac.getInstance(ALGORITHM);   // Mac isn't thread-safe: one instance per call
            mac.init(key);
            return Base64.getEncoder().encodeToString(mac.doFinal(input.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", e);
        }
    }
}
