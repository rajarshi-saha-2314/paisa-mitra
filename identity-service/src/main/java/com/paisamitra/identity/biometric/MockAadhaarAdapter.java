package com.paisamitra.identity.biometric;

import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Stand-in for a real Aadhaar biometric provider. Deterministic so demos and tests can force both outcomes:
 * a sample equal to {@value #MISMATCH_SAMPLE} (or blank) fails, anything else matches.
 */
@Component
public class MockAadhaarAdapter implements BiometricAuthPort {

    public static final String MISMATCH_SAMPLE = "MISMATCH";

    @Override
    public BiometricResult verify(String aadhaarNumber, String biometricSample) {
        if (biometricSample == null || biometricSample.isBlank() || MISMATCH_SAMPLE.equals(biometricSample)) {
            return new BiometricResult(false, null);
        }
        return new BiometricResult(true, "MOCK-AUA-" + UUID.randomUUID());
    }
}
