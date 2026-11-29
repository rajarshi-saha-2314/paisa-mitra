package com.paisamitra.gateway;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.paisamitra.common.security.JwtClaims;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.containers.GenericContainer;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The gateway end to end: real Redis (rate limits), real HTTP to two stub services that echo what they received,
 * and RS256 tokens signed by a test key.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
@Import(GatewayIT.TestJwt.class)
class GatewayIT {

    @SuppressWarnings("resource")
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:8.12-alpine").withExposedPorts(6379);
    static final AtomicInteger IDENTITY_HITS = new AtomicInteger();
    static final AtomicInteger LEDGER_HITS = new AtomicInteger();
    static final DisposableServer IDENTITY = stub("identity", IDENTITY_HITS);
    static final DisposableServer LEDGER = stub("ledger", LEDGER_HITS);
    static final DisposableServer MOCK_BILLERS = stub("mock-billers", new AtomicInteger());
    static final RSAKey KEY;

    static {
        REDIS.start();
        try {
            KEY = new RSAKeyGenerator(2048).keyID("test").generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A fake downstream service that echoes the path and identity headers it received. */
    private static DisposableServer stub(String name, AtomicInteger hits) {
        return HttpServer.create().port(0).handle((req, res) -> {
            hits.incrementAndGet();
            String body = "{\"service\":\"%s\",\"path\":\"%s\",\"userId\":\"%s\",\"role\":\"%s\",\"auth\":%s}".formatted(
                    name, req.uri(), req.requestHeaders().get("X-User-Id"), req.requestHeaders().get("X-Role"),
                    req.requestHeaders().contains("Authorization"));
            return res.header("Content-Type", "application/json").sendString(Mono.just(body));
        }).bindNow();
    }

    @AfterAll
    static void stopStubs() {
        IDENTITY.disposeNow();
        LEDGER.disposeNow();
        MOCK_BILLERS.disposeNow();
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("spring.data.redis.host", REDIS::getHost);
        r.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        r.add("paisamitra.gateway.identity-uri", () -> "http://localhost:" + IDENTITY.port());
        r.add("paisamitra.gateway.ledger-uri", () -> "http://localhost:" + LEDGER.port());
        r.add("paisamitra.gateway.cors-allowed-origins", () -> "http://localhost:5173");
        r.add("paisamitra.gateway.demo-chaos.enabled", () -> "true");
        r.add("management.server.port", () -> "0");   // random private management port
        r.add("paisamitra.gateway.demo-chaos.mock-billers-uri", () -> "http://localhost:" + MOCK_BILLERS.port());
    }

    @TestConfiguration
    static class TestJwt {
        @Bean
        @Primary
        ReactiveJwtDecoder testDecoder() throws JOSEException {
            NimbusReactiveJwtDecoder d = NimbusReactiveJwtDecoder.withPublicKey(KEY.toRSAPublicKey()).build();
            d.setJwtValidator(JwtValidators.createDefaultWithIssuer(JwtClaims.ISSUER));
            return d;
        }
    }

    @Autowired WebTestClient web;

    /** Every test starts with full rate-limit buckets (they're keyed by client IP, shared by all tests). */
    @org.junit.jupiter.api.BeforeEach
    void resetRateLimits() throws Exception {
        REDIS.execInContainer("redis-cli", "FLUSHALL");
    }

    private static String token(String userId, String role) {
        Instant now = Instant.now();
        var claims = JwtClaimsSet.builder().issuer(JwtClaims.ISSUER).subject(userId).claim(JwtClaims.ROLE, role)
                .issuedAt(now).expiresAt(now.plus(Duration.ofMinutes(15))).build();
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(KEY)))
                .encode(JwtEncoderParameters.from(JwsHeader.with(SignatureAlgorithm.RS256).build(), claims)).getTokenValue();
    }

    @Test
    void internalPathsAreDeniedWith404EvenForValidTokensAndNeverReachAService() {
        int before = IDENTITY_HITS.get() + LEDGER_HITS.get();
        String agent = token(UUID.randomUUID().toString(), "AGENT");
        for (String path : new String[]{"/internal/v1/otp/send", "/internal", "/internal/v1/customers/x/kyc"}) {
            web.post().uri(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + agent).exchange()
                    .expectStatus().isNotFound()
                    .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .expectBody().jsonPath("$.code").isEqualTo("NOT_FOUND");
        }
        // Path tricks that would reach /internal via an allowed route are refused outright.
        web.get().uri("/api/v1/ledger/../../internal/v1/otp/send").header(HttpHeaders.AUTHORIZATION, "Bearer " + agent)
                .exchange().expectStatus().isBadRequest();
        web.get().uri("/api/v1/ledger/%2e%2e/%2e%2e/internal/v1/otp/send").header(HttpHeaders.AUTHORIZATION, "Bearer " + agent)
                .exchange().expectStatus().isBadRequest();
        assertThat(IDENTITY_HITS.get() + LEDGER_HITS.get()).isEqualTo(before);
    }

    @Test
    void routesToTheRightServiceAndForwardsVerifiedIdentityReplacingSpoofedHeaders() {
        String userId = UUID.randomUUID().toString();
        web.get().uri("/api/v1/ledger/transactions")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(userId, "AGENT"))
                .header("X-User-Id", "attacker").header("X-Role", "ADMIN")   // spoof attempt
                .exchange().expectStatus().isOk()
                .expectBody()
                .jsonPath("$.service").isEqualTo("ledger")
                .jsonPath("$.userId").isEqualTo(userId)
                .jsonPath("$.role").isEqualTo("AGENT")
                .jsonPath("$.auth").isEqualTo(true);   // token forwarded: services re-verify

        web.get().uri("/api/v1/customers/abc").header(HttpHeaders.AUTHORIZATION, "Bearer " + token(userId, "AGENT"))
                .exchange().expectStatus().isOk().expectBody().jsonPath("$.service").isEqualTo("identity");
    }

    @Test
    void anonymousCallersCanOnlyReachPublicEndpointsAndCannotSpoofIdentity() {
        web.post().uri("/api/v1/auth/login").header("X-User-Id", "attacker").exchange()
                .expectStatus().isOk().expectBody()
                .jsonPath("$.service").isEqualTo("identity")
                .jsonPath("$.userId").isEqualTo("null");   // stripped, not forwarded
        web.get().uri("/api/v1/ledger/transactions").exchange()
                .expectStatus().isUnauthorized().expectBody().jsonPath("$.code").isEqualTo("UNAUTHENTICATED");
        web.get().uri("/api/v1/ledger/transactions").header(HttpHeaders.AUTHORIZATION, "Bearer not.a.jwt").exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void demoChaosControlsAreOpsOrAdminOnlyAndMapToMockBillers() {
        web.put().uri("/api/v1/ops/chaos").header(HttpHeaders.AUTHORIZATION, "Bearer " + token("a", "ADMIN"))
                .contentType(MediaType.APPLICATION_JSON).bodyValue("{}")
                .exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.service").isEqualTo("mock-billers").jsonPath("$.path").isEqualTo("/chaos");
        web.get().uri("/api/v1/ops/report-config").header(HttpHeaders.AUTHORIZATION, "Bearer " + token("o", "OPS"))
                .exchange().expectStatus().isOk().expectBody().jsonPath("$.path").isEqualTo("/reports/config");
        for (String role : new String[]{"AGENT", "CUSTOMER"}) {
            web.put().uri("/api/v1/ops/chaos").header(HttpHeaders.AUTHORIZATION, "Bearer " + token("x", role))
                    .contentType(MediaType.APPLICATION_JSON).bodyValue("{\"failureRate\":1}")
                    .exchange().expectStatus().isForbidden().expectBody().jsonPath("$.code").isEqualTo("ACCESS_DENIED");
        }
        web.get().uri("/api/v1/ops/chaos").exchange().expectStatus().isUnauthorized();
    }

    @org.springframework.beans.factory.annotation.Value("${local.management.port}") int managementPort;

    @Test
    void actuatorIsOnlyOnThePrivateManagementPortNeverOnThePublicOne() {
        String admin = "Bearer " + token("a", "ADMIN");
        for (String path : new String[]{"/actuator/prometheus", "/actuator/health", "/actuator/env"}) {
            web.get().uri(path).header(HttpHeaders.AUTHORIZATION, admin).exchange()
                    .expectStatus().isNotFound();   // :8080 is what ngrok publishes: no actuator there, even for ADMIN
        }
        WebTestClient management = WebTestClient.bindToServer().baseUrl("http://localhost:" + managementPort).build();
        management.get().uri("/actuator/health").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.status").isEqualTo("UP");
        management.get().uri("/actuator/env").exchange()   // not exposed (and unauthenticated callers are refused first)
                .expectStatus().value(s -> assertThat(s).isIn(401, 404));
    }

    @Test
    void unknownPathsAreProblemDetails404() {
        web.get().uri("/api/v1/nope").header(HttpHeaders.AUTHORIZATION, "Bearer " + token("u", "AGENT")).exchange()
                .expectStatus().isNotFound().expectBody().jsonPath("$.code").isEqualTo("NOT_FOUND");
    }

    @Test
    void corsAllowsOnlyConfiguredOrigins() {
        web.options().uri("/api/v1/ledger/cash-ins")
                .header("Origin", "http://localhost:5173")
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "Authorization,Idempotency-Key,ngrok-skip-browser-warning")
                .exchange().expectStatus().isOk()
                .expectHeader().valueEquals("Access-Control-Allow-Origin", "http://localhost:5173");
        web.options().uri("/api/v1/ledger/cash-ins")
                .header("Origin", "https://evil.example")
                .header("Access-Control-Request-Method", "POST")
                .exchange().expectStatus().isForbidden();
    }

    @Test
    void authEndpointsAreRateLimitedPerClientIp() {
        int limited = 0;
        for (int i = 0; i < 15; i++) {   // burst capacity is 10, refilling 1/s
            var result = web.post().uri("/api/v1/auth/refresh").exchange().returnResult(String.class);
            if (result.getStatus().value() == 429) {
                limited++;
                assertThat(result.getResponseHeaders().getFirst("Retry-After")).isEqualTo("1");
            }
        }
        assertThat(limited).isGreaterThanOrEqualTo(3);
        web.post().uri("/api/v1/auth/refresh").exchange()
                .expectStatus().isEqualTo(429)
                .expectBody().jsonPath("$.code").isEqualTo("RATE_LIMITED");
    }
}
