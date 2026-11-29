package com.paisamitra.notification.it;

import com.paisamitra.common.events.Topics;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.localstack.LocalStackContainer;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.Message;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Resume claim R9: ONE publish to the transaction topic reaches ALL THREE subscriber queues (SMS, push, audit), raw
 * (no SNS envelope); ops alerts reach only their own queue; every queue has a 5-strike DLQ.
 * Plain JUnit (no Spring app), so no listener competes for the messages.
 */
class SnsSqsFanOutIT {

    static LocalStackContainer localstack;
    static SnsClient sns;
    static SqsClient sqs;

    @BeforeAll
    static void start() {
        localstack = LocalStackWithTopology.start();
        sns = LocalStackWithTopology.sns(localstack);
        sqs = LocalStackWithTopology.sqs(localstack);
    }

    @AfterAll
    static void stop() {
        localstack.stop();
    }

    private String url(String queue) {
        return sqs.getQueueUrl(b -> b.queueName(queue)).queueUrl();
    }

    private List<Message> receive(String queue) {
        return sqs.receiveMessage(b -> b.queueUrl(url(queue)).maxNumberOfMessages(10).waitTimeSeconds(5)).messages();
    }

    @Test
    void onePublishFansOutToAllThreeTransactionQueuesAsRawJson() {
        String body = "{\"eventId\":\"" + UUID.randomUUID() + "\",\"type\":\"CASH_IN\"}";

        sns.publish(b -> b.topicArn(LocalStackWithTopology.topicArn(Topics.TXN_EVENTS)).message(body));

        for (String queue : List.of(Topics.QUEUE_SMS, Topics.QUEUE_PUSH, Topics.QUEUE_AUDIT)) {
            List<Message> messages = receive(queue);
            assertThat(messages).as(queue).hasSize(1);
            assertThat(messages.getFirst().body()).as(queue + " gets the raw event, not an SNS envelope").isEqualTo(body);
        }
        assertThat(receive(Topics.QUEUE_LOW_FLOAT)).as("ops queue must not get transaction events").isEmpty();
    }

    @Test
    void opsAlertsReachOnlyTheLowFloatQueue() {
        String body = "{\"eventId\":\"" + UUID.randomUUID() + "\",\"balancePaise\":150000}";

        sns.publish(b -> b.topicArn(LocalStackWithTopology.topicArn(Topics.OPS_ALERTS)).message(body));

        assertThat(receive(Topics.QUEUE_LOW_FLOAT)).extracting(Message::body).containsExactly(body);
        assertThat(receive(Topics.QUEUE_SMS)).isEmpty();
    }

    @Test
    void everyQueueDeadLettersAfterFiveFailedReceives() {
        for (String queue : List.of(Topics.QUEUE_SMS, Topics.QUEUE_PUSH, Topics.QUEUE_AUDIT, Topics.QUEUE_LOW_FLOAT)) {
            String redrive = sqs.getQueueAttributes(b -> b.queueUrl(url(queue)).attributeNamesWithStrings("RedrivePolicy"))
                    .attributesAsStrings().get("RedrivePolicy");
            assertThat(redrive).as(queue).contains(queue + "-dlq").contains("\"maxReceiveCount\":\"5\"");
        }
    }
}
