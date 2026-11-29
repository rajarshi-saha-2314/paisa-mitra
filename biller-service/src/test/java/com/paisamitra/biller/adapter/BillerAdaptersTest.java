package com.paisamitra.biller.adapter;

import com.paisamitra.biller.adapter.Adapters.DthAdapter;
import com.paisamitra.biller.adapter.Adapters.ElectricityAdapter;
import com.paisamitra.biller.adapter.Adapters.RechargeAdapter;
import com.paisamitra.biller.adapter.BillerAdapter.Paid;
import com.paisamitra.biller.adapter.BillerAdapter.PaymentRequest;
import com.paisamitra.biller.adapter.BillerAdapter.Rejected;
import com.paisamitra.biller.adapter.BillerAdapter.Unknown;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.net.ConnectException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.manyTimes;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * Each adapter speaks its biller's dialect, and every adapter classifies failures the same way:
 * never-reached → BillerUnreachableException (retry); ambiguous → Unknown (never retry the payment).
 */
class BillerAdaptersTest {

    private MockRestServiceServer server;
    private CircuitBreakerRegistry breakers;
    private ElectricityAdapter electricity;
    private DthAdapter dth;
    private RechargeAdapter recharge;
    private final PaymentRequest request = new PaymentRequest("TXN-1", "1234567890", 19_950);

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://biller");
        server = MockRestServiceServer.bindTo(builder).build();
        RestClient rest = builder.build();
        breakers = CircuitBreakerRegistry.of(CircuitBreakerConfig.custom()
                .slidingWindowSize(4).minimumNumberOfCalls(4).failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofMinutes(1)).build());
        electricity = new ElectricityAdapter(rest, breakers);
        dth = new DthAdapter(rest, breakers);
        recharge = new RechargeAdapter(rest, breakers);
    }

    @Test
    void electricityDialect() {
        server.expect(requestTo("http://biller/electricity/pay"))
                .andExpect(jsonPath("$.consumerNumber").value("1234567890"))
                .andExpect(jsonPath("$.amountPaise").value(19950))
                .andExpect(jsonPath("$.clientRef").value("TXN-1"))
                .andRespond(withSuccess("{\"status\":\"SUCCESS\",\"billerRef\":\"B-9\"}", MediaType.APPLICATION_JSON));
        assertThat(electricity.pay(request)).isEqualTo(new Paid("B-9"));
    }

    @Test
    void dthDialectSendsRupeeStringsAndMapsRejections() {
        server.expect(requestTo("http://biller/dth/pay"))
                .andExpect(jsonPath("$.amount").value("199.50"))       // exact paise → rupee string
                .andExpect(jsonPath("$.requestId").value("TXN-1"))
                .andRespond(withSuccess("{\"result\":\"REJECTED\",\"reason\":\"Inactive subscriber\"}",
                        MediaType.APPLICATION_JSON));
        assertThat(dth.pay(request)).isEqualTo(new Rejected("Inactive subscriber"));
    }

    @Test
    void rechargeDialectUsesNumericCodes() {
        server.expect(requestTo("http://biller/recharge/pay"))
                .andExpect(jsonPath("$.mobile").value("1234567890"))
                .andExpect(jsonPath("$.txnRef").value("TXN-1"))
                .andRespond(withSuccess("{\"code\":0,\"operatorRef\":\"OP-1\"}", MediaType.APPLICATION_JSON));
        assertThat(recharge.pay(request)).isEqualTo(new Paid("OP-1"));
    }

    @Test
    void neverReachedFailuresAreRetryable() {
        server.expect(requestTo("http://biller/electricity/pay")).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        assertThatThrownBy(() -> electricity.pay(request)).isInstanceOf(BillerUnreachableException.class);

        server.reset();
        server.expect(requestTo("http://biller/electricity/pay")).andRespond(withException(new ConnectException("refused")));
        assertThatThrownBy(() -> electricity.pay(request)).isInstanceOf(BillerUnreachableException.class);

        server.reset();
        server.expect(requestTo("http://biller/electricity/pay"))
                .andRespond(withException(new HttpConnectTimeoutException("connect timed out")));
        assertThatThrownBy(() -> electricity.pay(request)).isInstanceOf(BillerUnreachableException.class);
    }

    @Test
    void ambiguousFailuresAreUnknownNeverRetried() {
        server.expect(requestTo("http://biller/electricity/pay"))
                .andRespond(withException(new HttpTimeoutException("request timed out")));   // sent, no answer
        assertThat(electricity.pay(request)).isInstanceOf(Unknown.class);

        server.reset();
        server.expect(requestTo("http://biller/electricity/pay")).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
        assertThat(electricity.pay(request)).isInstanceOf(Unknown.class);
    }

    @Test
    void openCircuitFailsFastAsUnreachableWithoutCallingTheBiller() {
        server.expect(manyTimes(), requestTo("http://biller/recharge/pay"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        for (int i = 0; i < 4; i++) {
            assertThatThrownBy(() -> recharge.pay(request)).isInstanceOf(BillerUnreachableException.class);
        }
        assertThat(breakers.circuitBreaker("biller-RECHARGE").getState().name()).isEqualTo("OPEN");
        assertThatThrownBy(() -> recharge.pay(request)).isInstanceOf(BillerUnreachableException.class)
                .hasMessageContaining("Circuit breaker open");
    }
}
