package com.paisamitra.identity;

import com.paisamitra.identity.config.IdentityProperties;

import java.time.Duration;

/** Production defaults from application.yml as an object, for plain unit tests (no Spring context). */
public final class TestProperties {

    private TestProperties() {
    }

    public static IdentityProperties defaults() {
        return new IdentityProperties(
                new IdentityProperties.Jwt("paisamitra-identity", Duration.ofMinutes(15), Duration.ofDays(7), "", true),
                new IdentityProperties.Otp(Duration.ofMinutes(5), 3, Duration.ofSeconds(30), 3,
                        Duration.ofMinutes(15), Duration.ofHours(1), "unit-test-otp-hmac-secret-0123456789"),
                new IdentityProperties.Internal("unit-test-internal-token"),
                new IdentityProperties.Lookup(20, Duration.ofMinutes(10)),
                new IdentityProperties.BootstrapAdmin(null, null));
    }
}
