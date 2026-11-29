package com.paisamitra.identity.biometric;

/**
 * Port (hexagonal architecture) for Aadhaar biometric authentication.
 *
 * <p>Production would plug in an adapter for a licensed UIDAI AUA/KUA provider. PaisaMitra ships
 * {@link MockAadhaarAdapter}. The domain code depends only on this interface, so swapping providers
 * touches one class.
 */
public interface BiometricAuthPort {

    /**
     * @param aadhaarNumber   full 12-digit number: used for this call only, never stored or logged
     * @param biometricSample captured fingerprint/iris data (base64)
     */
    BiometricResult verify(String aadhaarNumber, String biometricSample);

    /** @param referenceId the provider's opaque transaction reference: the only thing we store */
    record BiometricResult(boolean matched, String referenceId) {
    }
}
