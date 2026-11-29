package com.paisamitra.biller.reconciliation;

import com.paisamitra.biller.adapter.BillerAdapter.StatusResult;
import com.paisamitra.biller.adapter.BillerAdapterFactory;
import com.paisamitra.biller.catalogue.BillerRepository;
import com.paisamitra.biller.jms.ResultPublisher;
import com.paisamitra.biller.payment.BillerPayment;
import com.paisamitra.biller.payment.PaymentStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Resolves UNKNOWN payments by ASKING the biller (GET /status/{reference}) instead of guessing:
 * <ul>
 *   <li>SUCCESS → final SUCCESS (ledger settles + pays commission)</li>
 *   <li>FAILED or NOT_FOUND → final FAILED (NOT_FOUND = the biller never received it) → ledger refunds the agent</li>
 *   <li>PENDING or biller still down → try again later with exponential backoff; flagged stuck after 24 h</li>
 * </ul>
 */
@Component
public class StatusPoller {

    private static final Logger log = LoggerFactory.getLogger(StatusPoller.class);

    private final PaymentStore store;
    private final BillerAdapterFactory adapters;
    private final BillerRepository billers;
    private final ResultPublisher results;

    public StatusPoller(PaymentStore store, BillerAdapterFactory adapters, BillerRepository billers,
                        ResultPublisher results) {
        this.store = store;
        this.adapters = adapters;
        this.billers = billers;
        this.results = results;
    }

    @Scheduled(fixedDelayString = "${paisamitra.reconciliation.poll-interval}")
    public void poll() {
        for (UUID id : store.claimDue()) {
            store.find(id).ifPresent(this::resolve);
        }
    }

    void resolve(BillerPayment p) {
        StatusResult status;
        try {
            var type = billers.findById(p.getBillerCode()).orElseThrow().getType();
            status = adapters.forType(type).status(p.getReference());
        } catch (RuntimeException e) {
            log.info("Status check for {} failed ({}): retrying later", p.getReference(), e.getMessage());
            store.reschedule(p.getId());
            return;
        }
        switch (status) {
            case SUCCESS -> store.succeed(p.getId(), p.getBillerTxnId()).ifPresent(results::publish);
            case FAILED -> store.fail(p.getId(), "Biller reports payment failed").ifPresent(results::publish);
            case NOT_FOUND -> store.fail(p.getId(), "Biller has no record of this payment (never received)")
                    .ifPresent(results::publish);
            case PENDING -> store.reschedule(p.getId());
        }
    }
}
