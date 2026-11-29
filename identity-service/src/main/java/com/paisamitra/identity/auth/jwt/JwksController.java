package com.paisamitra.identity.auth.jwt;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Publishes the PUBLIC signing key so the gateway/services can verify access tokens. */
@RestController
public class JwksController {

    private final JWKSet publicKeys;

    public JwksController(RSAKey jwtSigningKey) {
        // toPublicJWK() strips every private parameter: this set is safe to serve to anyone.
        this.publicKeys = new JWKSet(jwtSigningKey.toPublicJWK());
    }

    @GetMapping("/.well-known/jwks.json")
    public Map<String, Object> jwks() {
        return publicKeys.toJSONObject();
    }
}
