package com.paisamitra.notification.it;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.paisamitra.common.events.LowFloatEvent;
import com.paisamitra.common.events.Topics;
import com.paisamitra.common.events.TxnCompletedEvent;
import com.paisamitra.common.security.JwtClaims;
import com.paisamitra.notification.client.ContactClient;
import com.paisamitra.notification.template.Language;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.localstack.LocalStackContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import software.amazon.awssdk.services.sns.SnsClient;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * notification-service end to end: events published to SNS (as ledger does) → SQS → consumers → SMS in the
 * customer's language, agent push, append-only audit, ops alerts; duplicates produce one message.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(NotificationFlowIT.TestBeans.class)
class NotificationFlowIT {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");
    static final LocalStackContainer LOCALSTACK;
    static final RSAKey KEY;
    static final Map<UUID, ContactClient.CustomerContact> CONTACTS = new ConcurrentHashMap<>();

    static {
        POSTGRES.start();
        LOCALSTACK = LocalStackWithTopology.start();
        try {
            KEY = new RSAKeyGenerator(2048).keyID("test").generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        r.add("spring.datasource.username", POSTGRES::getUsername);
        r.add("spring.datasource.password", POSTGRES::getPassword);
        r.add("spring.cloud.aws.endpoint", () -> LOCALSTACK.getEndpoint().toString());
        r.add("spring.cloud.aws.region.static", () -> LocalStackWithTopology.REGION);
        r.add("spring.cloud.aws.credentials.access-key", LOCALSTACK::getAccessKey);
        r.add("spring.cloud.aws.credentials.secret-key", LOCALSTACK::getSecretKey);
    }

    @TestConfiguration
    static class TestBeans {
        @Bean
        @Primary
        ContactClient fakeContacts() {
            return id -> {
                var c = CONTACTS.get(id);
                if (c == null) {
                    throw new IllegalStateException("unknown customer " + id);
                }
                return c;
            };
        }

        @Bean
        @Primary
        JwtDecoder testDecoder() throws JOSEException {
            NimbusJwtDecoder d = NimbusJwtDecoder.withPublicKey(KEY.toRSAPublicKey()).build();
            d.setJwtValidator(JwtValidators.createDefaultWithIssuer(JwtClaims.ISSUER));
            return d;
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper json;
    @Autowired MockMvc mvc;
    @Autowired io.micrometer.core.instrument.MeterRegistry registry;

    @Test
    void reportsEveryDeadLetterQueueDepthFromSqs() {
        for (String dlq : new String[]{"notify-sms-dlq", "notify-push-dlq", "audit-log-dlq", "low-float-alerts-dlq"}) {
            assertThat(registry.get("paisamitra.sqs.dlq.depth").tag("queue", dlq).gauge().value()).as(dlq).isEqualTo(0.0);
        }
    }

    private final SnsClient sns = LocalStackWithTopology.sns(LOCALSTACK);

    private static String token(String role) {
        Instant now = Instant.now();
        var claims = JwtClaimsSet.builder().issuer(JwtClaims.ISSUER).subject(UUID.randomUUID().toString())
                .claim(JwtClaims.ROLE, role).issuedAt(now).expiresAt(now.plus(Duration.ofMinutes(5))).build();
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(KEY)))
                .encode(JwtEncoderParameters.from(JwsHeader.with(SignatureAlgorithm.RS256).build(), claims)).getTokenValue();
    }

    private UUID customer(String phone, Language language) {
        UUID id = UUID.randomUUID();
        CONTACTS.put(id, new ContactClient.CustomerContact(id, phone, "Test Customer", language));
        return id;
    }

    private TxnCompletedEvent event(String type, String outcome, long paise, UUID agent, UUID customer, String biller) {
        return new TxnCompletedEvent(UUID.randomUUID(), UUID.randomUUID(), "TXN-T-" + UUID.randomUUID().toString().substring(0, 6),
                type, outcome, paise, agent, customer, biller, Instant.now());
    }

    private void publish(String topic, Object event) {
        sns.publish(b -> b.topicArn(LocalStackWithTopology.topicArn(topic)).message(json.writeValueAsString(event)));
    }

    private long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    private void awaitCount(long expected, String sql, Object... args) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 20_000;
        while (System.currentTimeMillis() < deadline && count(sql, args) < expected) {
            Thread.sleep(200);
        }
        assertThat(count(sql, args)).isEqualTo(expected);
    }

    private String smsBody(UUID eventId) {
        return jdbc.queryForObject("select body from sent_notifications where event_id = ? and channel = 'SMS'",
                String.class, eventId);
    }

    @Test
    void customersGetReceiptsInTheirOwnLanguageAndAgentsGetPush() throws Exception {
        UUID agent = UUID.randomUUID();
        var hindi = event("CASH_IN", "COMPLETED", 50_000, agent, customer("+919800000001", Language.HI), null);
        var english = event("CASH_IN", "COMPLETED", 50_000, agent, customer("+919800000002", Language.EN), null);

        publish(Topics.TXN_EVENTS, hindi);
        publish(Topics.TXN_EVENTS, english);

        awaitCount(1, "select count(*) from sent_notifications where event_id = ? and channel = 'SMS'", hindi.eventId());
        awaitCount(1, "select count(*) from sent_notifications where event_id = ? and channel = 'SMS'", english.eventId());
        assertThat(smsBody(hindi.eventId())).contains("जमा", "Rs 500.00");
        assertThat(smsBody(english.eventId())).contains("deposited", "Rs 500.00");
        awaitCount(2, "select count(*) from sent_notifications where recipient = ? and channel = 'PUSH'", agent.toString());
        awaitCount(1, "select count(*) from audit_log where event_id = ?", hindi.eventId());
    }

    @Test
    void duplicateDeliveryProducesExactlyOneOfEachMessage() throws Exception {
        UUID agent = UUID.randomUUID();
        var e = event("CASH_OUT", "COMPLETED", 200_000, agent, customer("+919800000003", Language.EN), null);

        publish(Topics.TXN_EVENTS, e);
        publish(Topics.TXN_EVENTS, e);   // the ledger outbox is at-least-once

        awaitCount(1, "select count(*) from audit_log where event_id = ?", e.eventId());
        Thread.sleep(2_000);              // give the duplicate time to be processed (and ignored)
        assertThat(count("select count(*) from sent_notifications where event_id = ? and channel = 'SMS'", e.eventId())).isEqualTo(1);
        assertThat(count("select count(*) from sent_notifications where event_id = ? and channel = 'PUSH'", e.eventId())).isEqualTo(1);
        assertThat(count("select count(*) from audit_log where event_id = ?", e.eventId())).isEqualTo(1);
        assertThat(smsBody(e.eventId())).contains("withdrawn", "1800-123-4567");
    }

    @Test
    void agentOnlyEventsAndReversedBillsAreHandled() throws Exception {
        UUID agent = UUID.randomUUID();
        var topUp = event("FLOAT_TOPUP", "COMPLETED", 1_000_000, agent, null, null);
        var reversed = event("BILL_PAY", "REVERSED", 199_900, agent, customer("+919800000004", Language.EN), "BSES_DELHI");

        publish(Topics.TXN_EVENTS, topUp);
        publish(Topics.TXN_EVENTS, reversed);

        awaitCount(1, "select count(*) from sent_notifications where event_id = ? and channel = 'SMS'", reversed.eventId());
        assertThat(smsBody(reversed.eventId())).contains("BSES_DELHI", "failed", "returned to your agent");
        awaitCount(1, "select count(*) from sent_notifications where event_id = ? and channel = 'PUSH'", topUp.eventId());
        assertThat(count("select count(*) from sent_notifications where event_id = ? and channel = 'SMS'", topUp.eventId()))
                .isZero();
    }

    @Test
    void lowFloatAlertsAreRecordedForOpsAndApiIsOpsOnly() throws Exception {
        UUID agent = UUID.randomUUID();
        var alert = new LowFloatEvent(UUID.randomUUID(), agent, 150_000, 200_000, UUID.randomUUID(), Instant.now());

        publish(Topics.OPS_ALERTS, alert);

        awaitCount(1, "select count(*) from ops_alerts where event_id = ?", alert.eventId());
        mvc.perform(get("/api/v1/notifications/alerts").header("Authorization", "Bearer " + token("OPS")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.agent_id == '" + agent + "')].balance_paise").value(150000));
        mvc.perform(get("/api/v1/notifications").header("Authorization", "Bearer " + token("AGENT")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        mvc.perform(get("/api/v1/notifications")).andExpect(status().isUnauthorized());
    }
}
