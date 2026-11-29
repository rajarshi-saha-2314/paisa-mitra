package com.paisamitra.gateway.filter;

import com.paisamitra.common.security.JwtClaims;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Identity headers for downstream services. First STRIP any X-User-Id / X-Role the client sent (otherwise
 * anyone could claim to be anyone), then set them from the verified JWT. The original Authorization header is
 * forwarded unchanged, so services still verify the token themselves.
 */
@Component
public class UserHeadersFilter implements GlobalFilter, Ordered {

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerWebExchange stripped = exchange.mutate().request(r -> r.headers(h -> {
            h.remove(JwtClaims.USER_ID_HEADER);
            h.remove(JwtClaims.ROLE_HEADER);
        })).build();

        return exchange.getPrincipal()
                .ofType(JwtAuthenticationToken.class)
                .map(auth -> stripped.mutate().request(r -> r.headers(h -> {
                    h.set(JwtClaims.USER_ID_HEADER, auth.getToken().getSubject());
                    String role = auth.getToken().getClaimAsString(JwtClaims.ROLE);
                    if (role != null) {
                        h.set(JwtClaims.ROLE_HEADER, role);
                    }
                })).build())
                .defaultIfEmpty(stripped)
                .flatMap(chain::filter);
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
