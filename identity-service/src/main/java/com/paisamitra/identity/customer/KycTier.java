package com.paisamitra.identity.customer;

/** RBI-style KYC tiers; ledger-service applies different transaction limits per tier (Phase 2). */
public enum KycTier {
    /** Phone-verified only: low limits. */
    MIN_KYC,
    /** Aadhaar biometric verified: full limits. */
    FULL_KYC
}
