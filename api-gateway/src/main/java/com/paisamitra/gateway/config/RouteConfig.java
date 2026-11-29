package com.paisamitra.gateway.config;

import com.paisamitra.gateway.error.ProblemWriter;
import com.paisamitra.gateway.filter.RateLimitFilter;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.springframework.cloud.gateway.support.RouteMetadataUtils.CONNECT_TIMEOUT_ATTR;
import static org.springframework.cloud.gateway.support.RouteMetadataUtils.RESPONSE_TIMEOUT_ATTR;

/**
 * The public API surface. Anything not listed here is a 404, and /internal/** is additionally denied up front
 * by InternalPathDenyFilter.
 */
@Configuration
public class RouteConfig {

    static final int CONNECT_TIMEOUT_MS = 2_000;
    static final int RESPONSE_TIMEOUT_MS = 10_000;

    @Bean
    public RouteLocator routes(RouteLocatorBuilder builder, GatewayProperties props, ProblemWriter problems,
                               @Qualifier("userRateLimiter") RedisRateLimiter userLimiter,
                               @Qualifier("authRateLimiter") RedisRateLimiter authLimiter,
                               @Qualifier("userOrIpKeyResolver") KeyResolver userKey,
                               @Qualifier("ipKeyResolver") KeyResolver ipKey) {
        var authLimit = new RateLimitFilter(authLimiter, ipKey, "auth", problems);
        var userLimit = new RateLimitFilter(userLimiter, userKey, "user", problems);

        var routes = builder.routes()
                .route("identity-auth", r -> r.path("/api/v1/auth/**")
                        .filters(f -> f.filter(authLimit))
                        .metadata(CONNECT_TIMEOUT_ATTR, CONNECT_TIMEOUT_MS)
                        .metadata(RESPONSE_TIMEOUT_ATTR, RESPONSE_TIMEOUT_MS)
                        .uri(props.identityUri()))
                .route("identity", r -> r.path("/api/v1/me", "/api/v1/me/**", "/api/v1/agents/**", "/api/v1/customers/**",
                                "/.well-known/jwks.json")
                        .filters(f -> f.filter(userLimit))
                        .metadata(CONNECT_TIMEOUT_ATTR, CONNECT_TIMEOUT_MS)
                        .metadata(RESPONSE_TIMEOUT_ATTR, RESPONSE_TIMEOUT_MS)
                        .uri(props.identityUri()))
                .route("ledger", r -> r.path("/api/v1/ledger/**")
                        .filters(f -> f.filter(userLimit))
                        .metadata(CONNECT_TIMEOUT_ATTR, CONNECT_TIMEOUT_MS)
                        .metadata(RESPONSE_TIMEOUT_ATTR, RESPONSE_TIMEOUT_MS)
                        .uri(props.ledgerUri()))
                .route("biller", r -> r.path("/api/v1/billers", "/api/v1/billers/**")
                        .filters(f -> f.filter(userLimit))
                        .metadata(CONNECT_TIMEOUT_ATTR, CONNECT_TIMEOUT_MS)
                        .metadata(RESPONSE_TIMEOUT_ATTR, RESPONSE_TIMEOUT_MS)
                        .uri(props.billerUri()))
                .route("notification", r -> r.path("/api/v1/notifications", "/api/v1/notifications/**")
                        .filters(f -> f.filter(userLimit))
                        .metadata(CONNECT_TIMEOUT_ATTR, CONNECT_TIMEOUT_MS)
                        .metadata(RESPONSE_TIMEOUT_ATTR, RESPONSE_TIMEOUT_MS)
                        .uri(props.notificationUri()))
                .route("settlement", r -> r.path("/api/v1/settlement/**")
                        .filters(f -> f.filter(userLimit))
                        .metadata(CONNECT_TIMEOUT_ATTR, CONNECT_TIMEOUT_MS)
                        .metadata(RESPONSE_TIMEOUT_ATTR, 60_000)   // manual batch runs can take a while
                        .uri(props.settlementUri()));
        if (props.demoChaos().enabled()) {
            routes.route("demo-chaos", r -> r.path("/api/v1/ops/chaos")
                            .filters(f -> f.filter(userLimit).setPath("/chaos"))
                            .uri(props.demoChaos().mockBillersUri()))
                    .route("demo-report-config", r -> r.path("/api/v1/ops/report-config")
                            .filters(f -> f.filter(userLimit).setPath("/reports/config"))
                            .uri(props.demoChaos().mockBillersUri()));
        }
        return routes.build();
    }
}
