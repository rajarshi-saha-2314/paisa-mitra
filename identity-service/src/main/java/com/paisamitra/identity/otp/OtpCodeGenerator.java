package com.paisamitra.identity.otp;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;

/** 6-digit OTPs from a cryptographically secure RNG (java.util.Random would be predictable). */
@Component
public class OtpCodeGenerator {

    private final SecureRandom random = new SecureRandom();

    public String next() {
        return String.format("%06d", random.nextInt(1_000_000));
    }
}
