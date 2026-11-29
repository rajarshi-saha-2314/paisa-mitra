package com.paisamitra.gateway.filter;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.gateway.error.ProblemWriter;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.util.Locale;

/**
 * Service-to-service endpoints ({@code /internal/**}) must never be reachable from the internet.
 *
 * <p>Runs FIRST (before security and routing) and answers 404 (not 403: don't confirm they exist), even for a
 * valid JWT. It also refuses path tricks that could reach them through an allowed route, e.g.
 * {@code /api/v1/ledger/../../internal/...} (matches the ledger route, but the service would normalise it to
 * {@code /internal/...}) or percent-encoded dots and slashes.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class InternalPathDenyFilter implements WebFilter {

    private final ProblemWriter problems;

    public InternalPathDenyFilter(ProblemWriter problems) {
        this.problems = problems;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String rawPath = exchange.getRequest().getURI().getRawPath();
        String lower = rawPath.toLowerCase(Locale.ROOT);
        if (lower.contains("%2e") || lower.contains("%2f") || lower.contains("%5c") || lower.contains("\\")
                || hasDotSegment(rawPath)) {
            return problems.write(exchange, ErrorCode.MALFORMED_REQUEST, "Path traversal is not allowed");
        }
        String normalized = URI.create(rawPath).normalize().getPath().replaceAll("/{2,}", "/");
        if (normalized.equals("/internal") || normalized.startsWith("/internal/")) {
            return problems.write(exchange, ErrorCode.NOT_FOUND, "No such endpoint");
        }
        return chain.filter(exchange);
    }

    private static boolean hasDotSegment(String path) {
        for (String segment : path.split("/")) {
            if (segment.equals(".") || segment.equals("..")) {
                return true;
            }
        }
        return false;
    }
}
