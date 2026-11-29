package com.paisamitra.common.security;

/**
 * Conventions for service-to-service calls.
 *
 * <p>Endpoints under {@link #PATH_PREFIX} are never routed by the api-gateway (it denies them
 * explicitly) and require the shared secret in {@link #TOKEN_HEADER}.
 */
public final class InternalApi {

    public static final String PATH_PREFIX = "/internal/";
    public static final String TOKEN_HEADER = "X-Internal-Token";

    private InternalApi() {
    }
}
