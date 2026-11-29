package com.paisamitra.common.web.security;

import com.paisamitra.common.security.JwtClaims;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;

/** One definition of "JWT role claim -> Spring authority" for every service, so they can never disagree. */
public final class JwtRoles {

    private JwtRoles() {
    }

    /** Maps the {@code role} claim (e.g. "AGENT") to the authority "ROLE_AGENT", so hasRole('AGENT') works. */
    public static JwtAuthenticationConverter authenticationConverter() {
        var authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName(JwtClaims.ROLE);
        authorities.setAuthorityPrefix("ROLE_");
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        return converter;
    }
}
