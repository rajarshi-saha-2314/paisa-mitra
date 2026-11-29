package com.paisamitra.settlement.it;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.paisamitra.common.security.JwtClaims;
import com.paisamitra.settlement.scheduler.JobRunner;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.BeforeEach;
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
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Real Postgres (Batch job repository + our tables) and ONE stub HTTP server playing ledger, biller-service and the
 * billers' report endpoints, so each test scripts exactly what the outside world says.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(AbstractSettlementIT.TestJwt.class)
public abstract class AbstractSettlementIT {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");
    static final Stub STUB = new Stub();
    static final RSAKey KEY;

    static {
        POSTGRES.start();
        try {
            KEY = new RSAKeyGenerator(2048).keyID("t").generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        r.add("spring.datasource.username", POSTGRES::getUsername);
        r.add("spring.datasource.password", POSTGRES::getPassword);
        r.add("paisamitra.services.ledger", STUB::url);
        r.add("paisamitra.services.biller", STUB::url);
        r.add("paisamitra.services.biller-reports", STUB::url);
    }

    @TestConfiguration
    static class TestJwt {
        @Bean
        @Primary
        JwtDecoder testDecoder() throws JOSEException {
            NimbusJwtDecoder d = NimbusJwtDecoder.withPublicKey(KEY.toRSAPublicKey()).build();
            d.setJwtValidator(JwtValidators.createDefaultWithIssuer(JwtClaims.ISSUER));
            return d;
        }
    }

    @Autowired protected JobRunner runner;
    @Autowired protected JdbcTemplate jdbc;
    @Autowired protected MockMvc mvc;

    @BeforeEach
    void resetStub() {
        STUB.reset();
    }

    protected static String token(String role) {
        Instant now = Instant.now();
        var claims = JwtClaimsSet.builder().issuer(JwtClaims.ISSUER).subject(UUID.randomUUID().toString())
                .claim(JwtClaims.ROLE, role).issuedAt(now).expiresAt(now.plus(Duration.ofMinutes(5))).build();
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(KEY)))
                .encode(JwtEncoderParameters.from(JwsHeader.with(SignatureAlgorithm.RS256).build(), claims)).getTokenValue();
    }

    /** The outside world, scriptable per test. */
    static final class Stub {
        private final HttpServer server;
        private final JsonMapper json = JsonMapper.builder().build();
        final List<Map<String, Object>> billers = new CopyOnWriteArrayList<>();
        final Map<String, List<Map<String, Object>>> ledgerBillPayments = new ConcurrentHashMap<>();   // biller -> rows
        final Map<String, String> reports = new ConcurrentHashMap<>();                                // type -> CSV
        // Date-specific overrides (key "biller|yyyy-MM-dd" / "type|yyyy-MM-dd"); otherwise the lists above serve every day.
        final Map<String, List<Map<String, Object>>> ledgerByDay = new ConcurrentHashMap<>();
        final Map<String, String> reportsByDay = new ConcurrentHashMap<>();
        final List<Map<String, Object>> payables = new CopyOnWriteArrayList<>();
        final List<Map<String, Object>> settlementPosts = new CopyOnWriteArrayList<>();
        final List<Map<String, Object>> payoutPosts = new CopyOnWriteArrayList<>();
        private final Map<String, String> postedKeys = new ConcurrentHashMap<>();                   // external ref -> txn ref
        private final AtomicInteger seq = new AtomicInteger();

        Stub() {
            try {
                server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            server.createContext("/", this::handle);
            server.start();
        }

        String url() {
            return "http://localhost:" + server.getAddress().getPort();
        }

        void reset() {
            billers.clear();
            ledgerBillPayments.clear();
            reports.clear();
            ledgerByDay.clear();
            reportsByDay.clear();
            payables.clear();
            settlementPosts.clear();
            payoutPosts.clear();
        }

        @SuppressWarnings("unchecked")
        private void handle(HttpExchange ex) throws IOException {
            String path = ex.getRequestURI().getPath();
            String query = ex.getRequestURI().getQuery() == null ? "" : ex.getRequestURI().getQuery();
            Map<String, String> q = new ConcurrentHashMap<>();
            for (String kv : query.split("&")) {
                if (kv.contains("=")) {
                    q.put(kv.substring(0, kv.indexOf('=')), kv.substring(kv.indexOf('=') + 1));
                }
            }
            try {
                if (path.equals("/internal/v1/billers")) {
                    send(ex, 200, "application/json", json.writeValueAsString(billers));
                } else if (path.equals("/internal/v1/bill-payments")) {
                    String dayKey = q.get("billerCode") + "|" + q.get("date");
                    send(ex, 200, "application/json", json.writeValueAsString(ledgerByDay.containsKey(dayKey)
                            ? ledgerByDay.get(dayKey) : ledgerBillPayments.getOrDefault(q.get("billerCode"), List.of())));
                } else if (path.endsWith("/reports/daily")) {
                    String type = path.split("/")[1];
                    String empty = "biller_txn_id,reference,account_ref,amount_paise,status,paid_at\n";
                    String dayKey = type + "|" + q.get("date");
                    send(ex, 200, "text/csv", reportsByDay.containsKey(dayKey) ? reportsByDay.get(dayKey)
                            : reports.getOrDefault(type, empty));
                } else if (path.equals("/internal/v1/commission-payables")) {
                    send(ex, 200, "application/json", json.writeValueAsString(payables));
                } else if (path.equals("/internal/v1/settlements") || path.equals("/internal/v1/commission-payouts")) {
                    Map<String, Object> body = json.readValue(ex.getRequestBody().readAllBytes(), Map.class);
                    boolean settlement = path.endsWith("settlements");
                    (settlement ? settlementPosts : payoutPosts).add(body);
                    String key = settlement ? "SETTLE-" + body.get("billerCode") + "-" + body.get("businessDate")
                            : "PAYOUT-" + body.get("agentId") + "-" + body.get("period");
                    boolean replayed = postedKeys.containsKey(key);
                    String ref = postedKeys.computeIfAbsent(key, k -> "TXN-S-" + seq.incrementAndGet());
                    send(ex, replayed ? 200 : 201, "application/json", json.writeValueAsString(Map.of(
                            "reference", ref, "externalRef", key, "amountPaise", body.get("amountPaise"),
                            "state", "COMPLETED", "replayed", replayed)));
                } else {
                    send(ex, 404, "application/json", "{}");
                }
            } catch (RuntimeException e) {
                send(ex, 500, "application/json", "{}");
            }
        }

        private static void send(HttpExchange ex, int status, String type, String body) throws IOException {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", type);
            ex.sendResponseHeaders(status, bytes.length);
            ex.getResponseBody().write(bytes);
            ex.close();
        }
    }

    // ---- helpers to script a business day ----

    protected static void biller(String code, String type) {
        STUB.billers.add(Map.of("code", code, "name", code, "type", type, "active", true));
    }

    protected static void ledgerHas(String biller, String reference, long amountPaise) {
        STUB.ledgerBillPayments.computeIfAbsent(biller, b -> new CopyOnWriteArrayList<>())
                .add(Map.of("reference", reference, "accountRef", "1234567890", "amountPaise", amountPaise,
                        "initiatedAt", Instant.now().toString()));
    }

    protected static void billerReports(String type, String... rows) {
        StringBuilder csv = new StringBuilder("biller_txn_id,reference,account_ref,amount_paise,status,paid_at\n");
        for (String row : rows) {
            csv.append(row).append('\n');
        }
        STUB.reports.put(type, csv.toString());
    }

    /** Our completed bill payments for one specific day only (overrides {@link #ledgerHas} for that day). */
    protected static void ledgerHasOn(String biller, java.time.LocalDate day, String reference, long amountPaise) {
        STUB.ledgerByDay.computeIfAbsent(biller + "|" + day, k -> new CopyOnWriteArrayList<>())
                .add(Map.of("reference", reference, "accountRef", "1234567890", "amountPaise", amountPaise,
                        "initiatedAt", Instant.now().toString()));
    }

    /** The biller's file for one specific day (overrides {@link #billerReports} for that day). */
    protected static void billerReportsOn(String type, java.time.LocalDate day, String... rows) {
        StringBuilder csv = new StringBuilder("biller_txn_id,reference,account_ref,amount_paise,status,paid_at\n");
        for (String row : rows) {
            csv.append(row).append('\n');
        }
        STUB.reportsByDay.put(type + "|" + day, csv.toString());
    }

    /** CSV row: reference + amount (other columns filler). */
    protected static String row(String reference, long amountPaise) {
        return "MB-" + reference + "," + reference + ",1234567890," + amountPaise + ",SUCCESS," + Instant.now();
    }
}
