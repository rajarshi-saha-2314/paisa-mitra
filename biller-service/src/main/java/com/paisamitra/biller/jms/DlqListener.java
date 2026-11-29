package com.paisamitra.biller.jms;

import com.paisamitra.biller.metrics.BillerMetrics;
import com.paisamitra.biller.payment.PaymentStore;
import com.paisamitra.common.events.BillerDispatchMessage;
import com.paisamitra.common.events.JmsQueues;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jms.annotation.JmsListener;
import org.springframework.stereotype.Component;

/**
 * A dispatch that exhausted every redelivery (the biller stayed unreachable) lands here.
 * Nothing is lost and nothing is guessed: the payment becomes UNKNOWN + stuck (visible to ops), the ledger is told
 * UNKNOWN, and the reconciliation poller keeps asking the biller until it answers (NOT_FOUND = never paid = refund).
 */
@Component
public class DlqListener {

    private static final Logger log = LoggerFactory.getLogger(DlqListener.class);

    private final PaymentStore store;
    private final ResultPublisher results;
    private final BillerMetrics metrics;

    public DlqListener(PaymentStore store, ResultPublisher results, BillerMetrics metrics) {
        this.store = store;
        this.results = results;
        this.metrics = metrics;
    }

    @JmsListener(destination = JmsQueues.BILLER_DISPATCH_DLQ)
    public void onDeadLetter(BillerDispatchMessage message) {
        log.error("Dispatch {} dead-lettered after all retries: marking UNKNOWN + stuck for ops", message.reference());
        metrics.deadLettered();
        store.markDeadLettered(message).ifPresent(results::publish);
    }
}
