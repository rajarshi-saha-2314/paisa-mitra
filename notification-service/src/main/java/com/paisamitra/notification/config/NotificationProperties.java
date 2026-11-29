package com.paisamitra.notification.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "paisamitra")
public record NotificationProperties(@Valid @NotNull Identity identity) {

    public record Identity(@NotBlank String baseUrl, @NotBlank String internalApiToken, @NotBlank String jwtIssuer) {
    }
}
