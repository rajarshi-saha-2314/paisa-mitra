package com.paisamitra.common.security;

/**
 * JWT conventions shared by identity-service (which issues tokens) and the api-gateway
 * and services (which verify them). Keeping them in one place stops "role" vs "roles" bugs.
 */
public final class JwtClaims {

    /** {@code iss} of every access token issued by identity-service. */
    public static final String ISSUER = "paisamitra-identity";

    /** Custom claim holding the user's {@link Role} name, e.g. {@code "AGENT"}. */
    public static final String ROLE = "role";

    /** Headers the api-gateway adds after validating a token (Phase 3). */
    public static final String USER_ID_HEADER = "X-User-Id";
    public static final String ROLE_HEADER = "X-Role";

    private JwtClaims() {
    }
}
