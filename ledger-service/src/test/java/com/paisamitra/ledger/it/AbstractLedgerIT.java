package com.paisamitra.ledger.it;

import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.paisamitra.common.security.JwtClaims;
import com.paisamitra.common.security.Role;
import com.paisamitra.ledger.txn.CashInService;
import com.paisamitra.ledger.txn.CashOutService;
import com.paisamitra.ledger.txn.FloatTopUpService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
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
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.activemq.ArtemisContainer;
import org.testcontainers.localstack.LocalStackContainer;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Shared Postgres 18 + Redis 8 containers, a fake identity-service, and test-signed JWTs. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(AbstractLedgerIT.TestBeans.class)
public abstract class AbstractLedgerIT {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");
    @SuppressWarnings("resource")
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:8.12-alpine").withExposedPorts(6379);
    static final ArtemisContainer ARTEMIS = new ArtemisContainer("apache/activemq-artemis:2.44.0-alpine");
    /** Pinned 4.14.0: the last LocalStack image that runs without an auth token. */
    static final LocalStackContainer LOCALSTACK = new LocalStackContainer("localstack/localstack:4.14.0")
            .withServices("sns", "sqs");
    static final RSAKey TEST_KEY;

    static {
        POSTGRES.start();
        REDIS.start();
        ARTEMIS.start();
        LOCALSTACK.start();
        try {
            TEST_KEY = new RSAKeyGenerator(2048).keyID("test-key").generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void containerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("spring.artemis.broker-url", ARTEMIS::getBrokerUrl);
        registry.add("spring.artemis.user", ARTEMIS::getUser);
        registry.add("spring.artemis.password", ARTEMIS::getPassword);
        registry.add("spring.cloud.aws.endpoint", () -> LOCALSTACK.getEndpoint().toString());
        registry.add("spring.cloud.aws.region.static", LOCALSTACK::getRegion);
        registry.add("spring.cloud.aws.credentials.access-key", LOCALSTACK::getAccessKey);
        registry.add("spring.cloud.aws.credentials.secret-key", LOCALSTACK::getSecretKey);
    }

    @TestConfiguration
    static class TestBeans {
        @Bean
        @Primary
        FakeIdentityClient fakeIdentityClient() {
            return new FakeIdentityClient();
        }

        @Bean
        @Primary
        FakeBillerClient fakeBillerClient() {
            return new FakeBillerClient();
        }

        /** Trusts the test key instead of identity-service's JWKS. */
        @Bean
        @Primary
        JwtDecoder testJwtDecoder() throws JOSEException {
            NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(TEST_KEY.toRSAPublicKey()).build();
            decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(JwtClaims.ISSUER));
            return decoder;
        }
    }

    @Autowired protected MockMvc mvc;
    @Autowired protected JdbcTemplate jdbc;
    @Autowired protected FakeIdentityClient identity;
    @Autowired protected FloatTopUpService topUps;
    @Autowired protected CashInService cashIns;
    @Autowired protected CashOutService cashOuts;

    protected static final UUID OPS_USER = UUID.randomUUID();

    /** An access token exactly like identity-service issues (RS256, iss, sub, role). */
    protected static String token(UUID userId, Role role) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer(JwtClaims.ISSUER).subject(userId.toString())
                .claim(JwtClaims.ROLE, role.name()).issuedAt(now).expiresAt(now.plus(Duration.ofMinutes(15))).build();
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(TEST_KEY)))
                .encode(JwtEncoderParameters.from(JwsHeader.with(SignatureAlgorithm.RS256).build(), claims))
                .getTokenValue();
    }

    protected ResultActions postMoney(String url, String json, UUID userId, Role role, String idempotencyKey)
            throws Exception {
        var req = post(url).contentType(MediaType.APPLICATION_JSON).content(json)
                .header("Authorization", "Bearer " + token(userId, role));
        if (idempotencyKey != null) {
            req.header("Idempotency-Key", idempotencyKey);
        }
        return mvc.perform(req);
    }

    protected ResultActions getAs(String url, UUID userId, Role role) throws Exception {
        return mvc.perform(get(url).header("Authorization", "Bearer " + token(userId, role)));
    }

    protected static <T> T json(ResultActions result, String path) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), path);
    }

    protected long floatOf(UUID agentId) {
        return displayBalance("AGENT_FLOAT", agentId);
    }

    protected long walletOf(UUID customerId) {
        return displayBalance("CUSTOMER_WALLET", customerId);
    }

    private long displayBalance(String type, UUID owner) {
        Long v = jdbc.query("select balance_paise * normal_sign from accounts where account_type = ? and owner_id = ?",
                rs -> rs.next() ? rs.getLong(1) : 0L, type, owner);
        return v == null ? 0 : v;
    }
}
