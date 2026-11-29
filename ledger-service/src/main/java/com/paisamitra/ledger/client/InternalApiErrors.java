package com.paisamitra.ledger.client;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import org.springframework.http.HttpStatusCode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Maps another PaisaMitra service's Problem Details response back to the same {@link ErrorCode}, so e.g.
 * OTP_INVALID (with attemptsRemaining) or INVALID_ACCOUNT_REF reaches the agent unchanged. Anything else
 * (5xx, unknown code, unreadable body) becomes the caller-specific "service unavailable" code.
 */
final class InternalApiErrors {

    private static final Set<String> STANDARD_PROBLEM_FIELDS = Set.of("type", "title", "status", "detail", "instance", "code");

    private InternalApiErrors() {
    }

    static PaisaMitraException toException(HttpStatusCode status, Map<String, Object> problem, ErrorCode unavailable,
                                           String serviceName) {
        Object code = problem.get("code");
        if (status.is4xxClientError() && code instanceof String name) {
            try {
                ErrorCode errorCode = ErrorCode.valueOf(name);
                Map<String, Object> extra = new HashMap<>(problem);
                extra.keySet().removeAll(STANDARD_PROBLEM_FIELDS);
                Object detail = problem.getOrDefault("detail", errorCode.title());
                return new PaisaMitraException(errorCode, String.valueOf(detail), extra);
            } catch (IllegalArgumentException unknownCode) {
                // fall through
            }
        }
        return new PaisaMitraException(unavailable, serviceName + " error (HTTP " + status.value() + ")");
    }

    static Map<String, Object> readBody(InputStream body, JsonMapper json) {
        try {
            byte[] bytes = body.readAllBytes();
            if (bytes.length == 0) {
                return Map.of();
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> map = json.readValue(bytes, Map.class);
            return map;
        } catch (IOException | RuntimeException e) {
            return Map.of();
        }
    }
}
