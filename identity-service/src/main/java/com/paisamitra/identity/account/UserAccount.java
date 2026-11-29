package com.paisamitra.identity.account;

import com.paisamitra.common.security.Role;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Login credentials + lockout state for every user, whatever their role. */
@Entity
@Table(name = "user_accounts")
public class UserAccount {

    @Id
    private UUID id;

    @Column(name = "login_id", nullable = false, unique = true, updatable = false)
    private String loginId;

    /** BCrypt hash of the password (staff/agents) or MPIN (customers); null until a customer sets an MPIN. */
    @Column(name = "password_hash")
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private Role role;

    @Column(name = "full_name", nullable = false)
    private String fullName;

    private String phone;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AccountStatus status;

    /** CONSECUTIVE failed logins; reset only by a successful login (or an MPIN reset). */
    @Column(name = "failed_login_count", nullable = false)
    private int failedLoginCount;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Wrapper type on purpose: null tells Spring Data "new entity, INSERT" even though we assign the UUID ourselves. */
    @Version
    private Long version;

    protected UserAccount() {
        // for JPA
    }

    private UserAccount(UUID id, String loginId, String passwordHash, Role role, String fullName, String phone) {
        this.id = Objects.requireNonNull(id);
        this.loginId = Objects.requireNonNull(loginId);
        this.passwordHash = passwordHash;
        this.role = Objects.requireNonNull(role);
        this.fullName = Objects.requireNonNull(fullName);
        this.phone = phone;
        this.status = AccountStatus.ACTIVE;
    }

    public static UserAccount newStaffOrAgent(String loginId, String passwordHash, Role role, String fullName,
                                              String phone) {
        if (role == Role.CUSTOMER) {
            throw new IllegalArgumentException("Use newCustomer for customers");
        }
        return new UserAccount(UUID.randomUUID(), loginId, Objects.requireNonNull(passwordHash), role, fullName, phone);
    }

    /** Customers start WITHOUT a credential: they set their own MPIN via OTP (the agent never knows it). */
    public static UserAccount newCustomer(String phone, String fullName) {
        return new UserAccount(UUID.randomUUID(), phone, null, Role.CUSTOMER, fullName, phone);
    }

    public boolean isLockedAt(Instant now) {
        return lockedUntil != null && lockedUntil.isAfter(now);
    }

    public int recordFailedLogin() {
        return ++failedLoginCount;
    }

    public void lockUntil(Instant until) {
        this.lockedUntil = until;
    }

    public void clearFailedLogins() {
        this.failedLoginCount = 0;
        this.lockedUntil = null;
    }

    public void suspend() {
        this.status = AccountStatus.SUSPENDED;
    }

    public void changeCredential(String newHash) {
        this.passwordHash = Objects.requireNonNull(newHash);
        clearFailedLogins();
    }

    public UUID getId() {
        return id;
    }

    public String getLoginId() {
        return loginId;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public Role getRole() {
        return role;
    }

    public String getFullName() {
        return fullName;
    }

    public String getPhone() {
        return phone;
    }

    public AccountStatus getStatus() {
        return status;
    }

    public int getFailedLoginCount() {
        return failedLoginCount;
    }

    public Instant getLockedUntil() {
        return lockedUntil;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
