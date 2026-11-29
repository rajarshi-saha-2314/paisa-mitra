package com.paisamitra.ledger.it;

import com.paisamitra.common.events.LowFloatEvent;
import com.paisamitra.common.events.Topics;
import com.paisamitra.common.events.TxnCompletedEvent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.Message;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Ledger → outbox → SNS, over real LocalStack: finished transactions and low-float crossings are published (with
 * no personal data), exactly as notification-service will receive them.
 */
class LedgerEventsIT extends AbstractLedgerIT {

    static SqsClient sqs;
    static String txnQueueUrl;
    static String alertQueueUrl;

    @Autowired SnsClient sns;
    @Autowired JsonMapper json;

    @BeforeAll
    static void createProbeQueues() {
        sqs = SqsClient.builder().endpointOverride(LOCALSTACK.getEndpoint()).region(Region.of(LOCALSTACK.getRegion()))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(LOCALSTACK.getAccessKey(), LOCALSTACK.getSecretKey()))).build();
        SnsClient snsClient = SnsClient.builder().endpointOverride(LOCALSTACK.getEndpoint())
                .region(Region.of(LOCALSTACK.getRegion()))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(LOCALSTACK.getAccessKey(), LOCALSTACK.getSecretKey()))).build();
        txnQueueUrl = subscribeProbe(snsClient, Topics.TXN_EVENTS, "probe-txn-events");
        alertQueueUrl = subscribeProbe(snsClient, Topics.OPS_ALERTS, "probe-ops-alerts");
    }

    private static String subscribeProbe(SnsClient snsClient, String topic, String queue) {
        String topicArn = snsClient.createTopic(b -> b.name(topic)).topicArn();
        String url = sqs.createQueue(b -> b.queueName(queue)).queueUrl();
        String arn = sqs.getQueueAttributes(b -> b.queueUrl(url).attributeNamesWithStrings("QueueArn"))
                .attributesAsStrings().get("QueueArn");
        snsClient.subscribe(b -> b.topicArn(topicArn).protocol("sqs").endpoint(arn)
                .attributes(Map.of("RawMessageDelivery", "true")));
        return url;
    }

    private <T> List<T> await(String queueUrl, Class<T> type, Predicate<T> match, int expected) {
        List<T> found = new ArrayList<>();
        long deadline = System.currentTimeMillis() + 15_000;
        while (found.size() < expected && System.currentTimeMillis() < deadline) {
            for (Message m : sqs.receiveMessage(b -> b.queueUrl(queueUrl).maxNumberOfMessages(10).waitTimeSeconds(1))
                    .messages()) {
                T event = json.readValue(m.body(), type);
                if (match.test(event)) {
                    found.add(event);
                }
                sqs.deleteMessage(b -> b.queueUrl(queueUrl).receiptHandle(m.receiptHandle()));
            }
        }
        return found;
    }

    @Test
    void finishedTransactionsAndLowFloatCrossingsArePublishedOnceEach() throws Exception {
        UUID agent = UUID.randomUUID();
        UUID customer = UUID.randomUUID();
        topUps.topUp(OPS_USER, agent, 250_000);        // float Rs 2,500 (above the Rs 2,000 line)
        cashIns.cashIn(agent, customer, 100_000);      // -> Rs 1,500: CROSSES below the threshold
        cashIns.cashIn(agent, customer, 10_000);       // -> Rs 1,400: still below, no second alert

        List<TxnCompletedEvent> txnEvents = await(txnQueueUrl, TxnCompletedEvent.class,
                e -> agent.equals(e.agentId()), 3);
        assertThat(txnEvents).extracting(TxnCompletedEvent::type)
                .containsExactlyInAnyOrder("FLOAT_TOPUP", "CASH_IN", "CASH_IN");
        assertThat(txnEvents).allSatisfy(e -> {
            assertThat(e.outcome()).isEqualTo("COMPLETED");
            assertThat(e.eventId()).isNotNull();
            assertThat(e.reference()).startsWith("TXN-");
        });
        assertThat(txnEvents).filteredOn(e -> e.type().equals("CASH_IN"))
                .allSatisfy(e -> assertThat(e.customerId()).isEqualTo(customer));

        List<LowFloatEvent> alerts = await(alertQueueUrl, LowFloatEvent.class, e -> agent.equals(e.agentId()), 1);
        Thread.sleep(1_500);
        alerts.addAll(await(alertQueueUrl, LowFloatEvent.class, e -> agent.equals(e.agentId()), 1));
        assertThat(alerts).hasSize(1);                 // the crossing only
        assertThat(alerts.getFirst().balancePaise()).isEqualTo(150_000);
        assertThat(alerts.getFirst().thresholdPaise()).isEqualTo(200_000);

        assertThat(jdbc.queryForObject("select count(*) from outbox where published_at is null and destination like 'sns:%'",
                Long.class)).isZero();
    }
}
