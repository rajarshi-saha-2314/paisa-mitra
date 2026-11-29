package com.paisamitra.gateway.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.List;

@Validated
@ConfigurationProperties(prefix = "paisamitra.gateway")
public record GatewayProperties(
        @NotBlank String identityUri,
        @NotBlank String ledgerUri,
        @NotBlank String billerUri,
        @NotBlank String notificationUri,
        @NotBlank String settlementUri,
        @NotBlank String jwtIssuer,
        @NotEmpty List<String> corsAllowedOrigins,
        @Valid @NotNull Rate userRate,
        @Valid @NotNull Rate authRate,
        @Valid @NotNull DemoChaos demoChaos) {

    /**
     * Demo-only route to mock-billers' chaos and report controls (the dashboard's Chaos panel). Off unless enabled,
     * and even then OPS/ADMIN only: the mock has no auth of its own.
     */
    public record DemoChaos(boolean enabled, String mockBillersUri) {
    }

    /** Token bucket: refills {@code replenishRate} tokens per second, holds at most {@code burstCapacity}. */
    public record Rate(@Min(1) int replenishRate, @Min(1) int burstCapacity) {
    }
}
