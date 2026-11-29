package com.paisamitra.identity.auth.jwt;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.paisamitra.identity.config.IdentityProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import java.nio.file.Path;
import java.security.KeyPair;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;

/**
 * RS256 signing setup.
 *
 * <p>Why asymmetric (RS256) rather than a shared HMAC secret: only identity-service holds the private key,
 * so only it can MINT tokens. The gateway and other services get the public key from
 * {@code /.well-known/jwks.json} and can only VERIFY. A leaked gateway config can't forge logins.
 */
@Configuration
public class JwtKeyConfig {

    private static final Logger log = LoggerFactory.getLogger(JwtKeyConfig.class);

    @Bean
    public RSAKey jwtSigningKey(IdentityProperties props) {
        IdentityProperties.Jwt jwt = props.jwt();
        KeyPair keyPair;
        if (jwt.privateKeyPath() != null && !jwt.privateKeyPath().isBlank()) {
            keyPair = RsaKeys.readPkcs8Pem(Path.of(jwt.privateKeyPath()));
        } else if (jwt.allowGeneratedKey()) {
            log.warn("No JWT_PRIVATE_KEY_PATH set: using a throwaway RSA key (dev/test only). "
                    + "Tokens become invalid when this process restarts.");
            keyPair = RsaKeys.generate();
        } else {
            throw new IllegalStateException("JWT_PRIVATE_KEY_PATH is required outside the dev/test profiles");
        }
        try {
            return new RSAKey.Builder((RSAPublicKey) keyPair.getPublic())
                    .privateKey((RSAPrivateKey) keyPair.getPrivate())
                    .keyUse(KeyUse.SIGNATURE)
                    .algorithm(JWSAlgorithm.RS256)
                    // kid = RFC 7638 thumbprint: stable for the same key, changes automatically on rotation
                    .keyIDFromThumbprint()
                    .build();
        } catch (JOSEException e) {
            throw new IllegalStateException("Cannot build JWK from RSA key", e);
        }
    }

    @Bean
    public JwtEncoder jwtEncoder(RSAKey jwtSigningKey) {
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(jwtSigningKey)));
    }

    /** identity-service verifies its own tokens (for /me etc.) with the public half, checking iss + exp. */
    @Bean
    public JwtDecoder jwtDecoder(RSAKey jwtSigningKey, IdentityProperties props) throws JOSEException {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(jwtSigningKey.toRSAPublicKey()).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(props.jwt().issuer()));
        return decoder;
    }
}
