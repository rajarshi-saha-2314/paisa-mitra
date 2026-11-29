package com.paisamitra.biller.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties(prefix = "paisamitra")
public record BillerProperties(
        @Valid @NotNull Billers billers,
        @Valid @NotNull Reconciliation reconciliation,
        @Valid @NotNull Identity identity,
        @Valid @NotNull Internal internal) {

    /** Where the (mock) biller systems live, and how long we wait for them. */
    public record Billers(@NotBlank String baseUrl, @NotNull Duration connectTimeout, @NotNull Duration readTimeout) {
    }

    /**
     * UNKNOWN-payment poller: backoff doubles from {@code initialBackoff} up to {@code maxBackoff};
     * after {@code stuckAfter} unresolved, the payment is flagged for ops.
     */
    public record Reconciliation(@NotNull Duration initialBackoff, @NotNull Duration maxBackoff,
                                 @NotNull Duration stuckAfter, @Min(1) int batchSize) {
    }

    public record Identity(@NotBlank String baseUrl, @NotBlank String jwtIssuer) {
    }

    public record Internal(@NotBlank String apiToken) {
    }
}
