package com.paisamitra.identity.auth.jwt;

import com.nimbusds.jose.jwk.RSAKey;
import com.paisamitra.common.security.JwtClaims;
import com.paisamitra.common.security.Role;
import com.paisamitra.identity.TestProperties;
import com.paisamitra.identity.config.IdentityProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private final IdentityProperties props = TestProperties.defaults();
    private final JwtKeyConfig keyConfig = new JwtKeyConfig();
    private final RSAKey signingKey = keyConfig.jwtSigningKey(props);

    private JwtService serviceAt(Instant now) {
        return new JwtService(keyConfig.jwtEncoder(signingKey), Clock.fixed(now, ZoneOffset.UTC), props);
    }

    private JwtDecoder decoder() throws Exception {
        return keyConfig.jwtDecoder(signingKey, props);
    }

    @Test
    void issuesRs256TokenWithMinimalClaimsAnd15MinuteExpiry() throws Exception {
        UUID userId = UUID.randomUUID();
        JwtService.AccessToken token = serviceAt(Instant.now()).issue(userId, Role.AGENT);
        Jwt jwt = decoder().decode(token.value());

        assertThat(token.expiresInSeconds()).isEqualTo(900);
        assertThat(jwt.getHeaders()).containsEntry("alg", "RS256").containsEntry("kid", signingKey.getKeyID());
        assertThat(jwt.getSubject()).isEqualTo(userId.toString());
        assertThat(jwt.getClaimAsString(JwtClaims.ROLE)).isEqualTo("AGENT");
        assertThat(jwt.getClaimAsString("iss")).isEqualTo(JwtClaims.ISSUER);
        assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt())).isEqualTo(Duration.ofMinutes(15));
        // No personal data in a token that every service (and any log) may see.
        assertThat(jwt.getClaims()).containsOnlyKeys("iss", "sub", "role", "jti", "iat", "exp");
    }

    @Test
    void rejectsExpiredTokens() {
        String old = serviceAt(Instant.now().minus(Duration.ofHours(1))).issue(UUID.randomUUID(), Role.CUSTOMER).value();
        assertThatThrownBy(() -> decoder().decode(old)).isInstanceOf(BadJwtException.class);
    }

    @Test
    void rejectsTokensSignedByAnotherKey() {
        RSAKey otherKey = keyConfig.jwtSigningKey(props);
        String forged = new JwtService(keyConfig.jwtEncoder(otherKey), Clock.systemUTC(), props)
                .issue(UUID.randomUUID(), Role.ADMIN).value();
        assertThatThrownBy(() -> decoder().decode(forged)).isInstanceOf(BadJwtException.class);
    }

    @Test
    void loadsPkcs8PemAndDerivesTheSamePublicKey(@TempDir Path dir) throws Exception {
        KeyPair original = RsaKeys.generate();
        Path pem = Files.writeString(dir.resolve("jwt.pem"), RsaKeys.toPkcs8Pem(original));
        KeyPair loaded = RsaKeys.readPkcs8Pem(pem);
        assertThat(((RSAPublicKey) loaded.getPublic()).getModulus())
                .isEqualTo(((RSAPublicKey) original.getPublic()).getModulus());
    }

    @Test
    void explainsHowToConvertPkcs1Keys(@TempDir Path dir) throws Exception {
        Path pem = Files.writeString(dir.resolve("old.pem"),
                "-----BEGIN RSA PRIVATE KEY-----\nAAAA\n-----END RSA PRIVATE KEY-----\n");
        assertThatThrownBy(() -> RsaKeys.readPkcs8Pem(pem)).hasMessageContaining("openssl pkcs8 -topk8");
    }

    @Test
    void refusesToStartWithoutAKeyOutsideDevAndTest() {
        IdentityProperties prod = new IdentityProperties(
                new IdentityProperties.Jwt("paisamitra-identity", Duration.ofMinutes(15), Duration.ofDays(7), "", false),
                props.otp(), props.internal(), props.lookup(), props.bootstrapAdmin());
        assertThatThrownBy(() -> keyConfig.jwtSigningKey(prod)).hasMessageContaining("JWT_PRIVATE_KEY_PATH");
    }
}
