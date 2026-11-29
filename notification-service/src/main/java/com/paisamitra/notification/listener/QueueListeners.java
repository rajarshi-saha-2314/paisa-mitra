package com.paisamitra.notification.listener;

import com.paisamitra.common.events.LowFloatEvent;
import com.paisamitra.common.events.Topics;
import com.paisamitra.common.events.TxnCompletedEvent;
import io.awspring.cloud.sqs.annotation.SqsListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * One consumer per queue: the SNS fan-out gives each concern its own copy of every event, so a slow SMS gateway
 * never delays the audit log. Bodies are raw event JSON (RawMessageDelivery=true). Returning normally deletes the
 * message; throwing leaves it for redelivery (after 5 failed receives SQS moves it to the queue's DLQ).
 */
@Component
public class QueueListeners {

    private final NotificationHandlers handlers;
    private final JsonMapper json;

    public QueueListeners(NotificationHandlers handlers, JsonMapper json) {
        this.handlers = handlers;
        this.json = json;
    }

    @SqsListener(Topics.QUEUE_SMS)
    public void onSms(String body) {
        handlers.customerSms(json.readValue(body, TxnCompletedEvent.class));
    }

    @SqsListener(Topics.QUEUE_PUSH)
    public void onPush(String body) {
        handlers.agentPush(json.readValue(body, TxnCompletedEvent.class));
    }

    @SqsListener(Topics.QUEUE_AUDIT)
    public void onAudit(String body) {
        handlers.audit(json.readValue(body, TxnCompletedEvent.class), body);
    }

    @SqsListener(Topics.QUEUE_LOW_FLOAT)
    public void onLowFloat(String body) {
        handlers.lowFloat(json.readValue(body, LowFloatEvent.class));
    }
}
