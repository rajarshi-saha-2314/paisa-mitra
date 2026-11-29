package com.paisamitra.notification.it;

import org.testcontainers.localstack.LocalStackContainer;
import org.testcontainers.utility.MountableFile;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sqs.SqsClient;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;

/**
 * LocalStack (pinned 4.14.0, no auth token) running the REAL infra/localstack/init-aws.sh as its ready hook,
 * so tests exercise exactly the topology docker-compose creates.
 */
final class LocalStackWithTopology {

    static final String REGION = "ap-south-1";   // init-aws.sh creates everything in this region

    private LocalStackWithTopology() {
    }

    static LocalStackContainer start() {
        LocalStackContainer container = new LocalStackContainer("localstack/localstack:4.14.0")
                .withServices("sns", "sqs")
                .withEnv("AWS_DEFAULT_REGION", REGION)
                .withCopyFileToContainer(
                        MountableFile.forHostPath(Path.of("..", "infra", "localstack", "init-aws.sh"), 0755),
                        "/etc/localstack/init/ready.d/init-aws.sh");
        container.start();
        awaitInitScript(container);
        return container;
    }

    /** Ready hooks run AFTER LocalStack reports ready, so wait until the init stage says it completed. */
    private static void awaitInitScript(LocalStackContainer c) {
        HttpClient http = HttpClient.newHttpClient();
        long deadline = System.currentTimeMillis() + 60_000;
        while (System.currentTimeMillis() < deadline) {
            try {
                String body = http.send(HttpRequest.newBuilder(URI.create(c.getEndpoint() + "/_localstack/init/ready"))
                        .build(), HttpResponse.BodyHandlers.ofString()).body();
                if (body.replace(" ", "").contains("\"completed\":true")) {
                    return;
                }
                Thread.sleep(500);
            } catch (Exception e) {
                // not up yet
            }
        }
        throw new IllegalStateException("init-aws.sh did not complete within 60 s");
    }

    static SnsClient sns(LocalStackContainer c) {
        return SnsClient.builder().endpointOverride(c.getEndpoint()).region(Region.of(REGION))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(c.getAccessKey(), c.getSecretKey()))).build();
    }

    static SqsClient sqs(LocalStackContainer c) {
        return SqsClient.builder().endpointOverride(c.getEndpoint()).region(Region.of(REGION))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(c.getAccessKey(), c.getSecretKey()))).build();
    }

    static String topicArn(String topic) {
        return "arn:aws:sns:" + REGION + ":000000000000:" + topic;
    }
}
