package com.paisamitra.biller.adapter;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.UnknownHostException;
import java.net.http.HttpConnectTimeoutException;
import java.util.Map;

/**
 * Template Method: the fixed skeleton every biller call follows (circuit breaker → HTTP → classify the failure),
 * with the biller-specific parts (path, request shape, response shape) left to subclasses.
 *
 * <p>Failure classification is the money-safety rule:
 * <ul>
 *   <li>never reached (refused / connect timeout / 503 / circuit open) → {@link BillerUnreachableException} → retried</li>
 *   <li>sent but no clear answer (response timeout, other 5xx) → {@link Unknown} → poller asks /status</li>
 *   <li>4xx → {@link Rejected}: the biller refused our request, so no money was taken</li>
 * </ul>
 */
public abstract class HttpBillerAdapter implements BillerAdapter {

    private final RestClient rest;
    private final CircuitBreaker circuitBreaker;

    protected HttpBillerAdapter(RestClient rest, CircuitBreakerRegistry breakers) {
        this.rest = rest;
        this.circuitBreaker = breakers.circuitBreaker("biller-" + type());
    }

    /** e.g. "electricity" */
    protected abstract String pathSegment();

    /** Our request in this biller's dialect. */
    protected abstract Map<String, Object> toBillerRequest(PaymentRequest request);

    /** This biller's response, translated to Paid / Rejected. */
    protected abstract PayResult fromBillerResponse(Map<String, Object> response);

    @Override
    public final PayResult pay(PaymentRequest request) {
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> response = circuitBreaker.executeSupplier(() -> rest.post()
                    .uri("/" + pathSegment() + "/pay")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(toBillerRequest(request))
                    .retrieve()
                    .body(Map.class));
            return fromBillerResponse(response == null ? Map.of() : response);
        } catch (CallNotPermittedException e) {
            throw new BillerUnreachableException("Circuit breaker open for " + type(), e);
        } catch (HttpServerErrorException e) {
            if (e.getStatusCode().value() == 503) {
                throw new BillerUnreachableException("Biller unavailable (503)", e);
            }
            return new Unknown("Biller error HTTP " + e.getStatusCode().value());
        } catch (HttpClientErrorException e) {
            return new Rejected("Biller rejected request (HTTP " + e.getStatusCode().value() + ")");
        } catch (ResourceAccessException e) {
            if (neverSent(e)) {
                throw new BillerUnreachableException("Biller unreachable: " + e.getMessage(), e);
            }
            return new Unknown("No response from biller (" + e.getMessage() + ")");
        }
    }

    @Override
    public final StatusResult status(String reference) {
        @SuppressWarnings("unchecked")
        Map<String, Object> response = rest.get().uri("/" + pathSegment() + "/status/{ref}", reference)
                .retrieve().body(Map.class);
        Object status = response == null ? null : response.get("status");
        return status == null ? StatusResult.PENDING : StatusResult.valueOf(status.toString());
    }

    /** Errors that happen before any byte of the request reaches the biller. */
    private static boolean neverSent(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof ConnectException || t instanceof HttpConnectTimeoutException
                    || t instanceof UnknownHostException || t instanceof NoRouteToHostException) {
                return true;
            }
        }
        return false;
    }

    protected static String str(Map<String, Object> map, String key) {
        Object v = map.get(key);
        return v == null ? null : v.toString();
    }
}
