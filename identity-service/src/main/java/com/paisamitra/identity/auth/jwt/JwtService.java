package com.paisamitra.identity.auth.jwt;

import com.paisamitra.common.security.JwtClaims;
import com.paisamitra.common.security.Role;
import com.paisamitra.identity.config.IdentityProperties;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** Issues short-lived RS256 access tokens. Claims are kept minimal: who (sub) and what they may do (role). */
@Service
public class JwtService {

    private final JwtEncoder encoder;
    private final Clock clock;
    private final String issuer;
    private final Duration ttl;

    public JwtService(JwtEncoder encoder, Clock clock, IdentityProperties props) {
        this.encoder = encoder;
        this.clock = clock;
        this.issuer = props.jwt().issuer();
        this.ttl = props.jwt().accessTokenTtl();
    }

    public AccessToken issue(UUID userId, Role role) {
        Instant now = clock.instant();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject(userId.toString())
                .claim(JwtClaims.ROLE, role.name())
                .id(UUID.randomUUID().toString())   // jti: lets us trace/deny a specific token later if needed
                .issuedAt(now)
                .expiresAt(now.plus(ttl))
                .build();
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).build();
        String token = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new AccessToken(token, ttl.toSeconds());
    }

    public record AccessToken(String value, long expiresInSeconds) {
        @Override
        public String toString() {
            return "AccessToken[value=***, expiresInSeconds=" + expiresInSeconds + "]";
        }
    }
}
