package com.paisamitra.gateway.filter;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.gateway.error.ProblemWriter;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Applies a Redis token-bucket limit. Reuses Spring Cloud Gateway's RedisRateLimiter (an atomic Lua script, so
 * concurrent requests across gateway instances can't overspend the bucket) but answers 429 with a Problem
 * Details body instead of the built-in filter's empty response.
 */
public class RateLimitFilter implements GatewayFilter {

    private final RedisRateLimiter limiter;
    private final KeyResolver keyResolver;
    private final String bucket;
    private final ProblemWriter problems;

    public RateLimitFilter(RedisRateLimiter limiter, KeyResolver keyResolver, String bucket, ProblemWriter problems) {
        this.limiter = limiter;
        this.keyResolver = keyResolver;
        this.bucket = bucket;
        this.problems = problems;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        return keyResolver.resolve(exchange)
                .defaultIfEmpty("unknown")
                .flatMap(key -> limiter.isAllowed(bucket, bucket + ":" + key))   // namespaced: buckets never share keys
                .flatMap(response -> {
                    response.getHeaders().forEach(exchange.getResponse().getHeaders()::set);   // X-RateLimit-Remaining etc.
                    if (response.isAllowed()) {
                        return chain.filter(exchange);
                    }
                    exchange.getResponse().getHeaders().set("Retry-After", "1");
                    return problems.write(exchange, ErrorCode.RATE_LIMITED, "Too many requests. Slow down and retry.");
                });
    }
}
