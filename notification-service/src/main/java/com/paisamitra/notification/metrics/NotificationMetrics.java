package com.paisamitra.notification.metrics;

import com.paisamitra.common.events.Topics;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.sqs.SqsAsyncClient;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * {@code paisamitra_sqs_dlq_depth{queue}}: messages parked in each consumer's dead-letter queue (5 failed receives).
 * Unlike the biller DLQ, nothing drains these automatically: a non-zero value means a notification needs a human.
 */
@Component
public class NotificationMetrics {

    static final List<String> QUEUES = List.of(Topics.QUEUE_SMS, Topics.QUEUE_PUSH, Topics.QUEUE_AUDIT,
            Topics.QUEUE_LOW_FLOAT);

    private final SqsAsyncClient sqs;
    private final Map<String, String> urls = new ConcurrentHashMap<>();

    public NotificationMetrics(MeterRegistry registry, SqsAsyncClient sqs) {
        this.sqs = sqs;
        for (String queue : QUEUES) {
            String dlq = queue + "-dlq";
            Gauge.builder("paisamitra.sqs.dlq.depth", () -> depth(dlq))
                    .tag("queue", dlq)
                    .description("Messages waiting in an SQS dead-letter queue")
                    .register(registry);
        }
    }

    double depth(String queue) {
        try {
            String url = urls.computeIfAbsent(queue, q -> sqs.getQueueUrl(r -> r.queueName(q)).join().queueUrl());
            String n = sqs.getQueueAttributes(r -> r.queueUrl(url)
                            .attributeNames(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES))
                    .get(2, TimeUnit.SECONDS)
                    .attributes().get(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES);
            return n == null ? Double.NaN : Double.parseDouble(n);
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return Double.NaN;   // LocalStack/SQS unreachable: a gap in the graph, not a false "0"
        }
    }
}
