package com.paisamitra.gateway.error;

import com.paisamitra.common.error.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.webflux.error.ErrorWebExceptionHandler;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.ConnectException;
import java.util.concurrent.TimeoutException;

/**
 * Errors raised by the gateway itself (no route, service down, timeout) as Problem Details.
 * Order -2 runs before Spring Boot's default handler (-1), which would emit a different JSON shape.
 */
@Component
@Order(-2)
public class GatewayErrorHandler implements ErrorWebExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GatewayErrorHandler.class);

    private final ProblemWriter problems;

    public GatewayErrorHandler(ProblemWriter problems) {
        this.problems = problems;
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable ex) {
        ErrorCode code = classify(ex);
        if (code == ErrorCode.INTERNAL_ERROR) {
            log.error("Unhandled gateway error for {}", exchange.getRequest().getPath(), ex);
        }
        return problems.write(exchange, code, switch (code) {
            case NOT_FOUND -> "No such endpoint";
            case UPSTREAM_UNAVAILABLE -> "The service is temporarily unavailable. Please retry.";
            case UPSTREAM_TIMEOUT -> "The service took too long to respond. Please retry with the same Idempotency-Key.";
            case METHOD_NOT_ALLOWED -> "Method not allowed";
            case MALFORMED_REQUEST -> "Malformed request";
            default -> "Something went wrong. Please try again.";
        });
    }

    static ErrorCode classify(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t instanceof ConnectException) {
                return ErrorCode.UPSTREAM_UNAVAILABLE;
            }
            if (t instanceof TimeoutException) {
                return ErrorCode.UPSTREAM_TIMEOUT;
            }
        }
        if (ex instanceof ResponseStatusException rse) {
            return switch (rse.getStatusCode().value()) {
                case 404 -> ErrorCode.NOT_FOUND;
                case 405 -> ErrorCode.METHOD_NOT_ALLOWED;
                case 503 -> ErrorCode.UPSTREAM_UNAVAILABLE;
                case 504 -> ErrorCode.UPSTREAM_TIMEOUT;
                default -> rse.getStatusCode().is4xxClientError() ? ErrorCode.MALFORMED_REQUEST : ErrorCode.INTERNAL_ERROR;
            };
        }
        return ErrorCode.INTERNAL_ERROR;
    }
}
