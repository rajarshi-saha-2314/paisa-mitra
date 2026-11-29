package com.paisamitra.ledger.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties(prefix = "paisamitra")
public record LedgerProperties(
        @Valid @NotNull Identity identity,
        @Valid @NotNull Biller biller,
        @Valid @NotNull Idempotency idempotency,
        @Valid @NotNull OptimisticLock optimisticLock) {

    public record Identity(@NotBlank String baseUrl, @NotBlank String internalApiToken, @NotBlank String jwtIssuer) {
    }

    public record Biller(@NotBlank String baseUrl) {
    }

    /** IN_PROGRESS markers expire fast (crash safety); completed responses are kept for client retries. */
    public record Idempotency(@NotNull Duration inProgressTtl, @NotNull Duration completedTtl) {
    }

    public record OptimisticLock(@Min(1) int maxAttempts) {
    }
}
