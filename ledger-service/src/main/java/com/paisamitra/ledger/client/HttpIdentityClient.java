package com.paisamitra.ledger.client;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import com.paisamitra.common.security.InternalApi;
import com.paisamitra.ledger.config.LedgerProperties;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Calls identity-service's /internal/** API with the shared X-Internal-Token.
 *
 * <p>Short timeouts (2 s connect / 3 s read): an agent is standing at the counter; better to fail fast and
 * cleanly (nothing posted) than hang. identity's Problem Details are mapped back to the same {@link ErrorCode},
 * so e.g. OTP_INVALID with attemptsRemaining reaches the agent unchanged.
 */
@Component
public class HttpIdentityClient implements IdentityClient {

    private static final Set<String> STANDARD_PROBLEM_FIELDS = Set.of("type", "title", "status", "detail", "instance", "code");

    private final RestClient restClient;
    private final JsonMapper json;

    @org.springframework.beans.factory.annotation.Autowired
    public HttpIdentityClient(RestClient.Builder builder, LedgerProperties props, JsonMapper json) {
        this(builder, props, json, true);
    }

    /** {@code applyTimeouts=false} lets tests keep a MockRestServiceServer request factory on the builder. */
    HttpIdentityClient(RestClient.Builder builder, LedgerProperties props, JsonMapper json, boolean applyTimeouts) {
        this.json = json;
        if (applyTimeouts) {
            var requestFactory = new SimpleClientHttpRequestFactory();
            requestFactory.setConnectTimeout(Duration.ofSeconds(2));
            requestFactory.setReadTimeout(Duration.ofSeconds(3));
            builder.requestFactory(requestFactory);
        }
        this.restClient = builder
                .baseUrl(props.identity().baseUrl())
                .defaultHeader(InternalApi.TOKEN_HEADER, props.identity().internalApiToken())
                .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> {
                    throw toException(response.getStatusCode(), readBody(response.getBody()));
                })
                .build();
    }

    @Override
    public CustomerKyc customerKyc(UUID customerId) {
        return call(() -> restClient.get().uri("/internal/v1/customers/{id}/kyc", customerId)
                .retrieve().body(CustomerKyc.class));
    }

    @Override
    public void sendCashOutOtp(UUID customerId, String reference, long amountPaise, UUID agentId) {
        call(() -> restClient.post().uri("/internal/v1/otp/send").contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("customerId", customerId, "purpose", "CASH_OUT", "referenceId", reference,
                        "amountPaise", amountPaise, "agentId", agentId))
                .retrieve().toBodilessEntity());
    }

    @Override
    public void verifyCashOutOtp(UUID customerId, String reference, long amountPaise, String otp) {
        call(() -> restClient.post().uri("/internal/v1/otp/verify").contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("customerId", customerId, "purpose", "CASH_OUT", "referenceId", reference,
                        "amountPaise", amountPaise, "otp", otp))
                .retrieve().toBodilessEntity());
    }

    private <T> T call(java.util.function.Supplier<T> request) {
        try {
            return request.get();
        } catch (ResourceAccessException e) {   // connection refused, timeout, DNS...
            throw new PaisaMitraException(ErrorCode.IDENTITY_UNAVAILABLE, "Identity service is unreachable");
        }
    }

    private Map<String, Object> readBody(java.io.InputStream body) {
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

    /** 4xx with a code we know -> the same business error; anything else -> IDENTITY_UNAVAILABLE (503). */
    static PaisaMitraException toException(HttpStatusCode status, Map<String, Object> problem) {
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
        return new PaisaMitraException(ErrorCode.IDENTITY_UNAVAILABLE,
                "Identity service error (HTTP " + status.value() + ")");
    }
}
