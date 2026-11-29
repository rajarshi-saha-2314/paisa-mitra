package com.paisamitra.biller.it;

import com.paisamitra.common.events.BillerDispatchMessage;
import com.paisamitra.common.events.BillerResultMessage;
import com.paisamitra.common.events.BillerType;
import com.paisamitra.common.events.JmsQueues;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.activemq.ArtemisContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntFunction;

/**
 * Real Postgres + real Artemis (with our broker.xml, fast redelivery) + a stub biller on the JDK's built-in HTTP
 * server, whose responses each test scripts per path.
 */
@SpringBootTest
@ActiveProfiles("test")
public abstract class AbstractBillerIT {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");
    static final ArtemisContainer ARTEMIS = new ArtemisContainer("apache/activemq-artemis:2.44.0-alpine")
            .withCopyFileToContainer(MountableFile.forClasspathResource("broker-test.xml"),
                    "/var/lib/artemis-instance/etc-override/broker.xml");
    static final StubBiller STUB = new StubBiller();

    static {
        POSTGRES.start();
        ARTEMIS.start();
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        r.add("spring.datasource.username", POSTGRES::getUsername);
        r.add("spring.datasource.password", POSTGRES::getPassword);
        r.add("spring.artemis.broker-url", ARTEMIS::getBrokerUrl);
        r.add("spring.artemis.user", ARTEMIS::getUser);
        r.add("spring.artemis.password", ARTEMIS::getPassword);
        r.add("paisamitra.billers.base-url", STUB::baseUrl);
    }

    @Autowired protected JmsTemplate jms;
    @Autowired protected JdbcTemplate jdbc;
    @Autowired protected CircuitBreakerRegistry breakers;

    @BeforeEach
    void resetStubAndBreakers() {
        STUB.reset();
        breakers.getAllCircuitBreakers().forEach(cb -> cb.reset());
    }

    protected static BillerDispatchMessage dispatch(BillerType type, String accountRef) {
        String ref = "TXN-T-" + UUID.randomUUID().toString().substring(0, 8);
        String billerCode = switch (type) {
            case ELECTRICITY -> "BSES_DELHI";
            case DTH -> "TATA_PLAY";
            case RECHARGE -> "JIO_PREPAID";
        };
        return new BillerDispatchMessage(UUID.randomUUID(), ref, billerCode, type, accountRef, 19_900,
                UUID.randomUUID(), Instant.now());
    }

    protected void send(BillerDispatchMessage m) {
        jms.convertAndSend(JmsQueues.BILLER_DISPATCH, m);
    }

    /** Waits for the next result for this txn on biller.result (results for other txns are skipped). */
    protected BillerResultMessage awaitResult(UUID txnId, long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        jms.setReceiveTimeout(500);
        while (System.currentTimeMillis() < deadline) {
            Object o = jms.receiveAndConvert(JmsQueues.BILLER_RESULT);
            if (o instanceof BillerResultMessage r && r.txnId().equals(txnId)) {
                return r;
            }
        }
        throw new AssertionError("No result for " + txnId + " within " + timeoutMs + " ms");
    }

    protected Map<String, Object> payment(UUID txnId) {
        return jdbc.queryForMap("select * from biller_payments where txn_id = ?", txnId);
    }

    /** Minimal scriptable biller: per-path response function (call number → response) and call counters. */
    public static final class StubBiller {
        public record Reply(int status, String body, long delayMs) {
            public static Reply ok(String body) {
                return new Reply(200, body, 0);
            }
        }

        private final HttpServer server;
        private final Map<String, IntFunction<Reply>> routes = new ConcurrentHashMap<>();
        private final Map<String, AtomicInteger> calls = new ConcurrentHashMap<>();

        StubBiller() {
            try {
                server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            server.setExecutor(Executors.newCachedThreadPool());
            server.createContext("/", exchange -> {
                String path = exchange.getRequestURI().getPath();
                int n = calls.computeIfAbsent(path, p -> new AtomicInteger()).incrementAndGet();
                Reply reply = routes.getOrDefault(path, i -> new Reply(404, "{}", 0)).apply(n);
                try {
                    Thread.sleep(reply.delayMs());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                try {
                    exchange.sendResponseHeaders(reply.status(), bytes.length);
                    exchange.getResponseBody().write(bytes);
                } catch (IOException ignored) {
                    // client gave up (timeout): exactly the ambiguous case we simulate
                } finally {
                    exchange.close();
                }
            });
            server.start();
        }

        public String baseUrl() {
            return "http://localhost:" + server.getAddress().getPort();
        }

        public void on(String path, IntFunction<Reply> reply) {
            routes.put(path, reply);
        }

        public int calls(String path) {
            AtomicInteger c = calls.get(path);
            return c == null ? 0 : c.get();
        }

        void reset() {
            routes.clear();
            calls.clear();
        }
    }
}
