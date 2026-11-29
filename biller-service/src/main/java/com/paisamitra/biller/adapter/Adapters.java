package com.paisamitra.biller.adapter;

import com.paisamitra.common.dto.Money;
import com.paisamitra.common.events.BillerType;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

/** The three concrete adapters: each translates one biller's dialect. */
public final class Adapters {

    private Adapters() {
    }

    /** {@code {consumerNumber, amountPaise, clientRef}} → {@code {status: SUCCESS|FAILED, billerRef, message}} */
    @Component
    public static class ElectricityAdapter extends HttpBillerAdapter {
        public ElectricityAdapter(@Qualifier("billerRestClient") RestClient rest, CircuitBreakerRegistry breakers) {
            super(rest, breakers);
        }

        @Override
        public BillerType type() {
            return BillerType.ELECTRICITY;
        }

        @Override
        protected String pathSegment() {
            return "electricity";
        }

        @Override
        protected Map<String, Object> toBillerRequest(PaymentRequest r) {
            return Map.of("consumerNumber", r.accountRef(), "amountPaise", r.amountPaise(), "clientRef", r.reference());
        }

        @Override
        protected PayResult fromBillerResponse(Map<String, Object> resp) {
            return "SUCCESS".equals(str(resp, "status"))
                    ? new Paid(str(resp, "billerRef"))
                    : new Rejected(String.valueOf(resp.getOrDefault("message", "Rejected by biller")));
        }
    }

    /** {@code {subscriberId, amount: "199.00" (rupees), requestId}} → {@code {result: OK|REJECTED, dthTxnId, reason}} */
    @Component
    public static class DthAdapter extends HttpBillerAdapter {
        public DthAdapter(@Qualifier("billerRestClient") RestClient rest, CircuitBreakerRegistry breakers) {
            super(rest, breakers);
        }

        @Override
        public BillerType type() {
            return BillerType.DTH;
        }

        @Override
        protected String pathSegment() {
            return "dth";
        }

        @Override
        protected Map<String, Object> toBillerRequest(PaymentRequest r) {
            // This biller wants a rupee STRING; we convert exactly from paise (no floating point anywhere).
            return Map.of("subscriberId", r.accountRef(), "amount", Money.toRupeeString(r.amountPaise()),
                    "requestId", r.reference());
        }

        @Override
        protected PayResult fromBillerResponse(Map<String, Object> resp) {
            return "OK".equals(str(resp, "result"))
                    ? new Paid(str(resp, "dthTxnId"))
                    : new Rejected(String.valueOf(resp.getOrDefault("reason", "Rejected by biller")));
        }
    }

    /** {@code {mobile, amountPaise, txnRef}} → {@code {code: 0 (ok) | 1, operatorRef, error}} */
    @Component
    public static class RechargeAdapter extends HttpBillerAdapter {
        public RechargeAdapter(@Qualifier("billerRestClient") RestClient rest, CircuitBreakerRegistry breakers) {
            super(rest, breakers);
        }

        @Override
        public BillerType type() {
            return BillerType.RECHARGE;
        }

        @Override
        protected String pathSegment() {
            return "recharge";
        }

        @Override
        protected Map<String, Object> toBillerRequest(PaymentRequest r) {
            return Map.of("mobile", r.accountRef(), "amountPaise", r.amountPaise(), "txnRef", r.reference());
        }

        @Override
        protected PayResult fromBillerResponse(Map<String, Object> resp) {
            return "0".equals(str(resp, "code"))
                    ? new Paid(str(resp, "operatorRef"))
                    : new Rejected(String.valueOf(resp.getOrDefault("error", "Rejected by operator")));
        }
    }
}
