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

import java.time.Duration;
import java.util.Map;

/** biller-service's /internal/** API (X-Internal-Token), with the same fail-fast timeouts as the identity client. */
@Component
public class HttpBillerClient implements BillerClient {

    private final RestClient rest;

    public HttpBillerClient(RestClient.Builder builder, LedgerProperties props, JsonMapper json) {
        var requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(2));
        requestFactory.setReadTimeout(Duration.ofSeconds(3));
        this.rest = builder.clone()
                .baseUrl(props.biller().baseUrl())
                .requestFactory(requestFactory)
                .defaultHeader(InternalApi.TOKEN_HEADER, props.identity().internalApiToken())
                .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> {
                    throw InternalApiErrors.toException(response.getStatusCode(),
                            InternalApiErrors.readBody(response.getBody(), json), ErrorCode.BILLER_SERVICE_UNAVAILABLE,
                            "Biller service");
                })
                .build();
    }

    @Override
    public BillerInfo biller(String billerCode) {
        return call(() -> rest.get().uri("/internal/v1/billers/{code}", billerCode).retrieve().body(BillerInfo.class));
    }

    @Override
    public void validateAccount(String billerCode, String accountRef) {
        call(() -> rest.post().uri("/internal/v1/billers/{code}/validate", billerCode)
                .contentType(MediaType.APPLICATION_JSON).body(Map.of("accountRef", accountRef))
                .retrieve().toBodilessEntity());
    }

    private static <T> T call(java.util.function.Supplier<T> request) {
        try {
            return request.get();
        } catch (ResourceAccessException e) {
            throw new PaisaMitraException(ErrorCode.BILLER_SERVICE_UNAVAILABLE, "Biller service is unreachable");
        }
    }
}
