package com.paisamitra.identity.kyc;

import com.paisamitra.identity.customer.KycTier;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.UUID;

/**
 * One KYC tier change. Append-only: {@code @Immutable} stops Hibernate from ever issuing an UPDATE,
 * and a database trigger rejects UPDATE/DELETE from anywhere else.
 */
@Entity
@Immutable
@Table(name = "kyc_events")
public class KycEvent implements Persistable<UUID> {

    @Id
    private UUID id;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_tier")
    private KycTier fromTier;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_tier", nullable = false)
    private KycTier toTier;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private KycMethod method;

    @Column(name = "verified_by_agent", nullable = false)
    private UUID verifiedByAgent;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected KycEvent() {
    }

    public KycEvent(UUID customerId, KycTier fromTier, KycTier toTier, KycMethod method, UUID verifiedByAgent,
                    Instant createdAt) {
        this.id = UUID.randomUUID();
        this.customerId = customerId;
        this.fromTier = fromTier;
        this.toTier = toTier;
        this.method = method;
        this.verifiedByAgent = verifiedByAgent;
        this.createdAt = createdAt;
    }

    @Override
    public UUID getId() {
        return id;
    }

    /** Append-only: every KycEvent we save is new, so Spring Data always INSERTs (never SELECT + merge). */
    @Override
    public boolean isNew() {
        return true;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public KycTier getFromTier() {
        return fromTier;
    }

    public KycTier getToTier() {
        return toTier;
    }

    public KycMethod getMethod() {
        return method;
    }

    public UUID getVerifiedByAgent() {
        return verifiedByAgent;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
