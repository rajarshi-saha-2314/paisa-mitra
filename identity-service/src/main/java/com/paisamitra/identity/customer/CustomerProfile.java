package com.paisamitra.identity.customer;

import com.paisamitra.identity.account.UserAccount;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/** Customer-specific details; shares its primary key with the customer's {@link UserAccount}. */
@Entity
@Table(name = "customer_profiles")
public class CustomerProfile {

    @Id
    @Column(name = "user_id")
    private UUID userId;

    @MapsId
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id")
    private UserAccount account;

    @Enumerated(EnumType.STRING)
    @Column(name = "kyc_tier", nullable = false)
    private KycTier kycTier;

    /** Only the last 4 Aadhaar digits, ever. The column is CHAR(4): the full number can't be stored. */
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "aadhaar_last4", length = 4)
    private String aadhaarLast4;

    @Column(name = "biometric_ref_id")
    private String biometricRefId;

    @Column(name = "kyc_verified_at")
    private Instant kycVerifiedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "mpin_status", nullable = false)
    private MpinStatus mpinStatus;

    @Column(name = "mpin_set_at")
    private Instant mpinSetAt;

    @Column(name = "onboarded_by_agent", nullable = false, updatable = false)
    private UUID onboardedByAgent;

    @Enumerated(EnumType.STRING)
    @Column(name = "preferred_language", nullable = false)
    private Language preferredLanguage;

    protected CustomerProfile() {
    }

    public CustomerProfile(UserAccount account, UUID onboardedByAgent) {
        this(account, onboardedByAgent, Language.HI);
    }

    public CustomerProfile(UserAccount account, UUID onboardedByAgent, Language preferredLanguage) {
        this.account = account;
        this.onboardedByAgent = onboardedByAgent;
        this.preferredLanguage = preferredLanguage == null ? Language.HI : preferredLanguage;
        this.kycTier = KycTier.MIN_KYC;
        this.mpinStatus = MpinStatus.NOT_SET;
    }

    /**
     * @param aadhaarLast4   last 4 digits only: the caller must already have discarded the full number
     * @param biometricRefId opaque reference returned by the biometric provider
     */
    public void upgradeToFullKyc(String aadhaarLast4, String biometricRefId, Instant verifiedAt) {
        if (aadhaarLast4 == null || !aadhaarLast4.matches("\\d{4}")) {
            throw new IllegalArgumentException("aadhaarLast4 must be exactly 4 digits");
        }
        this.kycTier = KycTier.FULL_KYC;
        this.aadhaarLast4 = aadhaarLast4;
        this.biometricRefId = biometricRefId;
        this.kycVerifiedAt = verifiedAt;
    }

    public void activateMpin(Instant at) {
        this.mpinStatus = MpinStatus.ACTIVE;
        this.mpinSetAt = at;
    }

    public void changePreferredLanguage(Language language) {
        if (language == null) {
            throw new IllegalArgumentException("language is required");
        }
        this.preferredLanguage = language;
    }

    public void blockMpin() {
        this.mpinStatus = MpinStatus.BLOCKED;
    }

    public UUID getUserId() {
        return userId;
    }

    public UserAccount getAccount() {
        return account;
    }

    public KycTier getKycTier() {
        return kycTier;
    }

    public String getAadhaarLast4() {
        return aadhaarLast4;
    }

    public String getBiometricRefId() {
        return biometricRefId;
    }

    public Instant getKycVerifiedAt() {
        return kycVerifiedAt;
    }

    public MpinStatus getMpinStatus() {
        return mpinStatus;
    }

    public Instant getMpinSetAt() {
        return mpinSetAt;
    }

    public Language getPreferredLanguage() {
        return preferredLanguage;
    }

    public UUID getOnboardedByAgent() {
        return onboardedByAgent;
    }
}
