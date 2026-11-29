package com.paisamitra.ledger.events;

import com.paisamitra.common.events.LowFloatEvent;
import com.paisamitra.common.events.Topics;
import com.paisamitra.common.events.TxnCompletedEvent;
import com.paisamitra.ledger.outbox.OutboxService;
import com.paisamitra.ledger.txn.Transaction;
import com.paisamitra.ledger.txn.TxnState;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

/**
 * Domain events for notification-service, written to the transactional outbox (same DB transaction as the money
 * movement): an event is published if and only if the change it describes committed.
 */
@Component
public class LedgerEvents {

    private final OutboxService outbox;
    private final Clock clock;
    private final long lowFloatThresholdPaise;

    public LedgerEvents(OutboxService outbox, Clock clock,
                        @Value("${paisamitra.low-float.threshold-paise:200000}") long lowFloatThresholdPaise) {
        this.outbox = outbox;
        this.clock = clock;
        this.lowFloatThresholdPaise = lowFloatThresholdPaise;
    }

    /** Called by the state machine whenever a transaction reaches COMPLETED or REVERSED. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void transactionFinished(Transaction txn, TxnState outcome) {
        outbox.enqueue(Topics.SNS_PREFIX + Topics.TXN_EVENTS, Topics.TYPE_TXN_COMPLETED, txn.getId(),
                new TxnCompletedEvent(UUID.randomUUID(), txn.getId(), txn.getReference(), txn.getType().name(),
                        outcome.name(), txn.getAmountPaise(), txn.getAgentId(), txn.getCustomerId(),
                        txn.getBillerCode(), clock.instant()));
    }

    /**
     * Called by PostingService for every AGENT_FLOAT entry. Alerts only on the CROSSING (was >= threshold, now below),
     * so an agent who stays low doesn't trigger an alert per transaction; a top-up above the line re-arms it.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void agentFloatChanged(UUID agentId, UUID txnId, long balanceBeforePaise, long balanceAfterPaise) {
        if (balanceBeforePaise >= lowFloatThresholdPaise && balanceAfterPaise < lowFloatThresholdPaise) {
            outbox.enqueue(Topics.SNS_PREFIX + Topics.OPS_ALERTS, Topics.TYPE_LOW_FLOAT, txnId,
                    new LowFloatEvent(UUID.randomUUID(), agentId, balanceAfterPaise, lowFloatThresholdPaise, txnId,
                            clock.instant()));
        }
    }

    public long lowFloatThresholdPaise() {
        return lowFloatThresholdPaise;
    }
}
