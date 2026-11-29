package com.paisamitra.settlement.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "paisamitra")
public record SettlementProperties(
        @Valid @NotNull Urls services,
        @Valid @NotNull Identity identity,
        @NotBlank String internalApiToken) {

    /** ledger (postings, our side of recon), biller-service (catalogue), mock-billers (daily CSV files). */
    public record Urls(@NotBlank String ledger, @NotBlank String biller, @NotBlank String billerReports) {
    }

    public record Identity(@NotBlank String baseUrl, @NotBlank String jwtIssuer) {
    }
}
