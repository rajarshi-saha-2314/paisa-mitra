package com.paisamitra.gateway.error;

import com.paisamitra.common.error.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.net.ConnectException;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;

class GatewayErrorHandlerTest {

    @Test
    void mapsGatewayFailuresToStableCodes() {
        assertThat(GatewayErrorHandler.classify(new ResponseStatusException(HttpStatus.NOT_FOUND)))
                .isEqualTo(ErrorCode.NOT_FOUND);
        assertThat(GatewayErrorHandler.classify(new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT)))
                .isEqualTo(ErrorCode.UPSTREAM_TIMEOUT);
        assertThat(GatewayErrorHandler.classify(new RuntimeException(new ConnectException("refused"))))
                .isEqualTo(ErrorCode.UPSTREAM_UNAVAILABLE);
        assertThat(GatewayErrorHandler.classify(new TimeoutException()))
                .isEqualTo(ErrorCode.UPSTREAM_TIMEOUT);
        assertThat(GatewayErrorHandler.classify(new IllegalStateException("bug")))
                .isEqualTo(ErrorCode.INTERNAL_ERROR);
    }
}
