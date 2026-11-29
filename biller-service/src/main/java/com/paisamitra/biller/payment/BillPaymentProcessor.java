package com.paisamitra.biller.payment;

import com.paisamitra.biller.adapter.BillerAdapter;
import com.paisamitra.biller.adapter.BillerAdapter.Paid;
import com.paisamitra.biller.adapter.BillerAdapter.PaymentRequest;
import com.paisamitra.biller.adapter.BillerAdapter.Rejected;
import com.paisamitra.biller.adapter.BillerAdapter.Unknown;
import com.paisamitra.biller.adapter.BillerAdapterFactory;
import com.paisamitra.biller.adapter.BillerUnreachableException;
import com.paisamitra.biller.jms.ResultPublisher;
import com.paisamitra.biller.payment.PaymentStore.AlreadyFinal;
import com.paisamitra.biller.payment.PaymentStore.AlreadyUnknown;
import com.paisamitra.biller.payment.PaymentStore.Proceed;
import com.paisamitra.biller.payment.PaymentStore.WasInFlight;
import com.paisamitra.common.events.BillerDispatchMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Handles one "please pay" message, idempotently:
 * <ol>
 *   <li>begin (tx): seen before? replay the final result / leave UNKNOWN to the poller / never re-pay in-flight</li>
 *   <li>call the biller (no tx held)</li>
 *   <li>record the outcome (tx) and publish it to the ledger</li>
 * </ol>
 * "Unreachable" is rethrown, so the JMS transaction rolls back and Artemis redelivers with backoff (then DLQ).
 */
@Service
public class BillPaymentProcessor {

    private static final Logger log = LoggerFactory.getLogger(BillPaymentProcessor.class);

    private final PaymentStore store;
    private final BillerAdapterFactory adapters;
    private final ResultPublisher results;

    public BillPaymentProcessor(PaymentStore store, BillerAdapterFactory adapters, ResultPublisher results) {
        this.store = store;
        this.adapters = adapters;
        this.results = results;
    }

    public void process(BillerDispatchMessage m) {
        switch (store.begin(m)) {
            case AlreadyFinal(BillerPayment p) -> {
                log.info("Duplicate dispatch for {}: re-publishing final result {}", m.reference(), p.getStatus());
                results.publish(p);
            }
            case AlreadyUnknown() -> log.info("Dispatch for {} is UNKNOWN; the poller owns it", m.reference());
            case WasInFlight(BillerPayment p) -> {
                log.warn("Dispatch for {} found mid-call from a crashed attempt: marking UNKNOWN", m.reference());
                store.markUnknown(p.getId(), "Previous attempt interrupted mid-call", false).ifPresent(results::publish);
            }
            case Proceed(var paymentId) -> pay(m, paymentId);
        }
    }

    private void pay(BillerDispatchMessage m, java.util.UUID paymentId) {
        BillerAdapter adapter = adapters.forType(m.billerType());
        BillerAdapter.PayResult result;
        try {
            result = adapter.pay(new PaymentRequest(m.reference(), m.accountRef(), m.amountPaise()));
        } catch (BillerUnreachableException e) {
            log.info("Biller unreachable for {} ({}): will be redelivered", m.reference(), e.getMessage());
            store.retryPending(paymentId, e.getMessage());
            throw e;   // JMS rollback → redelivery with backoff → DLQ after max attempts
        }
        switch (result) {
            case Paid(String billerTxnId) -> store.succeed(paymentId, billerTxnId).ifPresent(results::publish);
            case Rejected(String reason) -> store.fail(paymentId, reason).ifPresent(results::publish);
            case Unknown(String reason) -> {
                log.warn("Outcome UNKNOWN for {} ({}): handing to the reconciliation poller", m.reference(), reason);
                store.markUnknown(paymentId, reason, false).ifPresent(results::publish);
            }
        }
    }
}
