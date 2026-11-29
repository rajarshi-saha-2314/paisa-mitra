package com.paisamitra.gateway.config;

import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;
import java.util.Optional;

/**
 * Two token buckets:
 * <ul>
 *   <li>{@code user}: per logged-in user (10/s, burst 20); anonymous callers fall back to their IP.</li>
 *   <li>{@code auth}: per client IP on /api/v1/auth/** (1/s, burst 10), slowing credential stuffing on top of
 *       identity-service's per-account lockout.</li>
 * </ul>
 * Client IP = the TCP peer address. Phase 7 (ngrok in front) revisits trusting X-Forwarded-For.
 */
@Configuration
public class RateLimitConfig {

    @Bean
    @Primary
    public RedisRateLimiter userRateLimiter(GatewayProperties props) {
        return new RedisRateLimiter(props.userRate().replenishRate(), props.userRate().burstCapacity(), 1);
    }

    @Bean
    public RedisRateLimiter authRateLimiter(GatewayProperties props) {
        return new RedisRateLimiter(props.authRate().replenishRate(), props.authRate().burstCapacity(), 1);
    }

    @Bean
    @Primary
    public KeyResolver userOrIpKeyResolver() {
        return exchange -> exchange.getPrincipal()
                .map(principal -> "user:" + principal.getName())
                .switchIfEmpty(Mono.fromSupplier(() -> "ip:" + clientIp(exchange.getRequest().getRemoteAddress())));
    }

    @Bean
    public KeyResolver ipKeyResolver() {
        return exchange -> Mono.just("ip:" + clientIp(exchange.getRequest().getRemoteAddress()));
    }

    private static String clientIp(InetSocketAddress address) {
        return Optional.ofNullable(address)
                .map(a -> a.getAddress() != null ? a.getAddress().getHostAddress() : a.getHostString())
                .orElse("unknown");
    }
}
