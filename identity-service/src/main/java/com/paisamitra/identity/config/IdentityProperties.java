package com.paisamitra.identity.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * All identity-service settings under {@code paisamitra.*}, bound and validated at startup.
 * A missing secret fails the boot immediately instead of surfacing as a confusing runtime error.
 */
@Validated
@ConfigurationProperties(prefix = "paisamitra")
public record IdentityProperties(
        @Valid @NotNull Jwt jwt,
        @Valid @NotNull Otp otp,
        @Valid @NotNull Internal internal,
        @Valid @NotNull Lookup lookup,
        @Valid @NotNull BootstrapAdmin bootstrapAdmin) {

    /**
     * @param privateKeyPath    PKCS#8 PEM file with the RS256 signing key; blank = generate (only if allowed)
     * @param allowGeneratedKey true only in dev/test: generate a throwaway key per run when no file is given
     */
    public record Jwt(
            @NotBlank String issuer,
            @NotNull Duration accessTokenTtl,
            @NotNull Duration refreshTokenTtl,
            String privateKeyPath,
            boolean allowGeneratedKey) {
    }

    /**
     * @param stateTtl how long we remember that an OTP was issued/used/locked, so verify can say
     *                 "expired" vs "already used" vs "not found" after the OTP itself is gone
     */
    public record Otp(
            @NotNull Duration ttl,
            @Min(1) int maxAttempts,
            @NotNull Duration resendGap,
            @Min(1) int maxSends,
            @NotNull Duration sendWindow,
            @NotNull Duration stateTtl,
            @NotBlank @Size(min = 16, message = "must be at least 16 characters") String hmacSecret) {
    }

    public record Internal(@NotBlank @Size(min = 8) String apiToken) {
    }

    /** Customer phone lookups allowed per caller per window (privacy: stops bulk scraping). */
    public record Lookup(@Min(1) int maxPerWindow, @NotNull Duration window) {
    }

    /** First ADMIN account; both blank = skip bootstrap. */
    public record BootstrapAdmin(String login, String password) {
    }
}
