package com.paisamitra.biller.config;

import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

@Configuration
public class ResilienceConfig {

    /**
     * One circuit breaker per biller type ("biller-ELECTRICITY", ...): if 50% of the last 20 calls failed
     * (connection errors, timeouts, 5xx), stop calling that biller for 30 s. Failing fast protects our threads and
     * gives a struggling biller room to recover; while OPEN, calls count as "never reached" and are retried later
     * via JMS redelivery. 4xx responses are our request's fault, not the biller's health, so they don't count.
     */
    @Bean
    @Primary
    public CircuitBreakerRegistry billerCircuitBreakers() {
        return CircuitBreakerRegistry.of(CircuitBreakerConfig.custom()
                .slidingWindowSize(20)
                .minimumNumberOfCalls(10)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .permittedNumberOfCallsInHalfOpenState(3)
                .ignoreExceptions(HttpClientErrorException.class)
                .build());
    }

    /**
     * JDK HttpClient: it reports a CONNECT timeout (HttpConnectTimeoutException: request never sent, safe to retry)
     * differently from a RESPONSE timeout (HttpTimeoutException: the biller may have processed it: UNKNOWN).
     * That distinction is the heart of our no-double-payment rule.
     */
    @Bean
    public RestClient billerRestClient(RestClient.Builder builder, BillerProperties props) {
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(props.billers().connectTimeout()).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(props.billers().readTimeout());
        return builder.baseUrl(props.billers().baseUrl()).requestFactory(requestFactory).build();
    }
}
