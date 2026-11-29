package com.paisamitra.ledger.outbox;

import com.paisamitra.common.events.JmsQueues;
import com.paisamitra.common.events.Topics;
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
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.model.MessageAttributeValue;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Transactional outbox, read side: publishes pending messages, then marks them published.
 * Destinations: a JMS queue name ("biller.dispatch") or an SNS topic ("sns:paisamitra-txn-events").
 *
 * <p>Delivery is AT LEAST ONCE: if the DB commit fails after a successful send, the message goes out again on the
 * next run. Losing a message would strand money (or a receipt); duplicates are harmless because every consumer
 * de-duplicates (biller-service by txnId, notification-service by eventId).
 *
 * <p>Each message is published independently: if SNS is down, bill-pay dispatches to JMS still go out (and vice
 * versa). A failed message simply stays unpublished and is retried on the next run.
 */
@Component
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final int BATCH = 50;

    private final OutboxRepository outbox;
    private final JmsTemplate jms;
    private final SnsClient sns;
    private final TransactionRepository transactions;
    private final TxnStateMachine stateMachine;
    private final Clock clock;
    private final Map<String, String> topicArns = new ConcurrentHashMap<>();

    public OutboxRelay(OutboxRepository outbox, JmsTemplate jms, SnsClient sns, TransactionRepository transactions,
                       TxnStateMachine stateMachine, Clock clock) {
        this.outbox = outbox;
        this.jms = jms;
        this.sns = sns;
        this.transactions = transactions;
        this.stateMachine = stateMachine;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${paisamitra.outbox.relay-interval:500ms}")
    @Transactional
    public void relay() {
        List<OutboxEvent> pending = outbox.lockUnpublished(BATCH);
        for (OutboxEvent event : pending) {
            try {
                if (event.getDestination().startsWith(Topics.SNS_PREFIX)) {
                    publishToSns(event);
                } else {
                    publishToJms(event);
                }
            } catch (RuntimeException e) {
                log.warn("Outbox message {} to {} not published yet ({}); will retry", event.getId(),
                        event.getDestination(), e.getMessage());
                continue;   // stays unpublished; others in the batch still go out
            }
            event.markPublished(clock.instant());
            if (JmsQueues.BILLER_DISPATCH.equals(event.getDestination())) {
                transactions.findById(event.getAggregateId())
                        .filter(t -> t.getState() == TxnState.FUNDS_BLOCKED)   // a result may already have arrived
                        .ifPresent(t -> stateMachine.transition(t, TxnState.SENT_TO_BILLER, "dispatched to biller-service"));
            }
        }
    }

    private void publishToJms(OutboxEvent event) {
        // Send the stored JSON as-is, with the logical type id the consumers' converter expects.
        jms.send(event.getDestination(), session -> {
            TextMessage message = session.createTextMessage(event.getPayload());
            message.setStringProperty(JmsQueues.TYPE_PROPERTY, event.getTypeId());
            return message;
        });
    }

    private void publishToSns(OutboxEvent event) {
        String topic = event.getDestination().substring(Topics.SNS_PREFIX.length());
        sns.publish(b -> b.topicArn(topicArn(topic))
                .message(event.getPayload())
                .messageAttributes(Map.of(Topics.EVENT_TYPE_ATTRIBUTE,
                        MessageAttributeValue.builder().dataType("String").stringValue(event.getTypeId()).build())));
    }

    /** CreateTopic is idempotent (returns the existing ARN), so it doubles as a lookup; cached after first use. */
    private String topicArn(String topic) {
        return topicArns.computeIfAbsent(topic, t -> sns.createTopic(b -> b.name(t)).topicArn());
    }
}
