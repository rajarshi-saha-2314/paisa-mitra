package com.paisamitra.ledger.outbox;

import com.paisamitra.common.events.JmsQueues;
import com.paisamitra.ledger.txn.TransactionRepository;
import com.paisamitra.ledger.txn.TxnState;
import com.paisamitra.ledger.txn.TxnStateMachine;
import jakarta.jms.TextMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;

/**
 * Transactional outbox, read side: publishes pending messages to JMS, then marks them published.
 *
 * <p>Delivery is AT LEAST ONCE: if the DB commit fails after a successful send, the message goes out again on the
 * next run. That's deliberate (losing a message would strand money in suspense) and safe, because biller-service
 * de-duplicates by txnId.
 */
@Component
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final int BATCH = 50;

    private final OutboxRepository outbox;
    private final JmsTemplate jms;
    private final TransactionRepository transactions;
    private final TxnStateMachine stateMachine;
    private final Clock clock;

    public OutboxRelay(OutboxRepository outbox, JmsTemplate jms, TransactionRepository transactions,
                       TxnStateMachine stateMachine, Clock clock) {
        this.outbox = outbox;
        this.jms = jms;
        this.transactions = transactions;
        this.stateMachine = stateMachine;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${paisamitra.outbox.relay-interval:500ms}")
    @Transactional
    public void relay() {
        List<OutboxEvent> pending = outbox.lockUnpublished(BATCH);
        for (OutboxEvent event : pending) {
            // Send the stored JSON as-is, with the logical type id the consumers' converter expects.
            jms.send(event.getDestination(), session -> {
                TextMessage message = session.createTextMessage(event.getPayload());
                message.setStringProperty(JmsQueues.TYPE_PROPERTY, event.getTypeId());
                return message;
            });
            event.markPublished(clock.instant());
            if (JmsQueues.BILLER_DISPATCH.equals(event.getDestination())) {
                transactions.findById(event.getAggregateId())
                        .filter(t -> t.getState() == TxnState.FUNDS_BLOCKED)   // a result may already have arrived
                        .ifPresent(t -> stateMachine.transition(t, TxnState.SENT_TO_BILLER, "dispatched to biller-service"));
            }
        }
        if (!pending.isEmpty()) {
            log.debug("Relayed {} outbox message(s)", pending.size());
        }
    }
}
