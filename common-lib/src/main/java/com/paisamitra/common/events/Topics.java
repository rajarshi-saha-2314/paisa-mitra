package com.paisamitra.common.events;

/**
 * SNS topics and their SQS subscriber queues (created by infra/localstack/init-aws.sh), plus the event type ids
 * sent as the {@value #EVENT_TYPE_ATTRIBUTE} message attribute.
 */
public final class Topics {

    public static final String TXN_EVENTS = "paisamitra-txn-events";
    public static final String OPS_ALERTS = "paisamitra-ops-alerts";

    public static final String QUEUE_SMS = "notify-sms";
    public static final String QUEUE_PUSH = "notify-push";
    public static final String QUEUE_AUDIT = "audit-log";
    public static final String QUEUE_LOW_FLOAT = "low-float-alerts";

    public static final String EVENT_TYPE_ATTRIBUTE = "eventType";
    public static final String TYPE_TXN_COMPLETED = "TxnCompleted";
    public static final String TYPE_LOW_FLOAT = "LowFloat";

    /** Outbox destination prefix that routes a message to SNS instead of JMS. */
    public static final String SNS_PREFIX = "sns:";

    private Topics() {
    }
}
