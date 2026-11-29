package com.paisamitra.identity.it;

import com.jayway.jsonpath.JsonPath;
import com.paisamitra.identity.otp.sender.OtpSender;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Real Postgres 18 + Redis 8 via Testcontainers. Singleton containers (started once per JVM, removed by Ryuk)
 * so every IT class shares one Spring context and one pair of containers.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(AbstractIntegrationTest.SmsCapture.class)
public abstract class AbstractIntegrationTest {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");
    @SuppressWarnings("resource")
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:8.12-alpine").withExposedPorts(6379);

    static {
        POSTGRES.start();
        REDIS.start();
    }

    @DynamicPropertySource
    static void containerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    }

    protected static final String INTERNAL_TOKEN = "test-internal-token";
    private static final AtomicLong PHONE_SEQ = new AtomicLong(ThreadLocalRandom.current().nextLong(100_000_000L, 800_000_000L));

    @Autowired protected MockMvc mvc;
    @Autowired protected CapturingOtpSender sms;
    @Autowired protected StringRedisTemplate redis;
    @Autowired protected JdbcTemplate jdbc;

    /** Unique Indian mobile number per call, so tests never collide on login IDs or rate limits. */
    protected static String newPhone() {
        return "+919" + String.format("%09d", PHONE_SEQ.incrementAndGet());
    }

    protected ResultActions postJson(String url, String json, String bearer) throws Exception {
        var req = post(url).contentType(MediaType.APPLICATION_JSON).content(json);
        if (bearer != null) {
            req.header("Authorization", "Bearer " + bearer);
        }
        return mvc.perform(req);
    }

    protected ResultActions internalPost(String url, String json) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(json)
                .header("X-Internal-Token", INTERNAL_TOKEN));
    }

    protected ResultActions getWith(String url, String bearer) throws Exception {
        return mvc.perform(get(url).header("Authorization", "Bearer " + bearer));
    }

    protected static <T> T json(ResultActions result, String path) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), path);
    }

    protected String login(String loginId, String password) throws Exception {
        return json(postJson("/api/v1/auth/login",
                "{\"loginId\":\"%s\",\"password\":\"%s\"}".formatted(loginId, password), null), "$.accessToken");
    }

    protected String adminToken() throws Exception {
        return login("admin", "admin-test-password");
    }

    protected record Agent(UUID id, String phone, String password, String token) {
    }

    protected Agent newAgent() throws Exception {
        String phone = newPhone();
        String password = "agent-pass-123";
        String id = json(postJson("/api/v1/agents", """
                {"fullName":"Ramesh Kumar","phone":"%s","password":"%s","shopName":"Ramesh Kirana Store",
                 "pincode":"841301","district":"Saran","state":"Bihar"}""".formatted(phone, password), adminToken()),
                "$.id");
        return new Agent(UUID.fromString(id), phone, password, login(phone, password));
    }

    protected record Customer(UUID id, String phone) {
    }

    protected Customer onboardCustomer(Agent agent) throws Exception {
        String phone = newPhone();
        String id = json(postJson("/api/v1/customers",
                "{\"fullName\":\"Sita Devi\",\"phone\":\"%s\"}".formatted(phone), agent.token()), "$.id");
        return new Customer(UUID.fromString(id), phone);
    }

    /** Stand-in for SMS delivery: remembers every message so tests can read the OTP the customer received. */
    public static class CapturingOtpSender implements OtpSender {
        private static final Pattern OTP = Pattern.compile("OTP (\\d{6})");
        private final Map<String, List<String>> messages = new ConcurrentHashMap<>();

        @Override
        public void send(String phone, String message) {
            messages.computeIfAbsent(phone, p -> new CopyOnWriteArrayList<>()).add(message);
        }

        public String lastMessage(String phone) {
            List<String> list = messages.getOrDefault(phone, List.of());
            return list.isEmpty() ? null : list.getLast();
        }

        public String lastOtp(String phone) {
            Matcher m = OTP.matcher(lastMessage(phone));
            return m.find() ? m.group(1) : null;
        }
    }

    @TestConfiguration
    static class SmsCapture {
        @Bean
        @Primary
        CapturingOtpSender capturingOtpSender() {
            return new CapturingOtpSender();
        }
    }
}
