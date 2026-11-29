package com.paisamitra.ledger.idempotency;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import com.paisamitra.ledger.config.LedgerProperties;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.json.JsonMapper;

import java.lang.annotation.Annotation;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;

/**
 * Exactly-once semantics for money-moving POSTs on flaky networks (an agent taps "Pay" twice, or the
 * response is lost and the app retries).
 *
 * <ol>
 *   <li>{@code SET key IN_PROGRESS NX}: atomic, so of 10 simultaneous duplicates exactly ONE wins the right to run.</li>
 *   <li>Losers: still IN_PROGRESS → 409 + Retry-After; finished → the stored response is replayed;
 *       different request body → 422 (a key belongs to one request only).</li>
 *   <li>The winner runs the business logic, then stores the final response (24 h).</li>
 * </ol>
 * The IN_PROGRESS marker has a short TTL (60 s): if the instance dies mid-request, the key frees itself.
 * Transient failures (5xx, 429, CONCURRENT_UPDATE) are NOT stored: the key is released so a retry can succeed.
 */
@Aspect
@Component
public class IdempotencyAspect {

    public static final String HEADER = "Idempotency-Key";
    public static final String REPLAYED_HEADER = "Idempotent-Replayed";

    private final StringRedisTemplate redis;
    private final JsonMapper json;
    private final Duration inProgressTtl;
    private final Duration completedTtl;

    public IdempotencyAspect(StringRedisTemplate redis, JsonMapper json, LedgerProperties props) {
        this.redis = redis;
        this.json = json;
        this.inProgressTtl = props.idempotency().inProgressTtl();
        this.completedTtl = props.idempotency().completedTtl();
    }

    @Around("@annotation(com.paisamitra.ledger.idempotency.Idempotent)")
    public Object around(ProceedingJoinPoint joinPoint) throws Throwable {
        HttpServletRequest request =
                ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes()).getRequest();
        String key = request.getHeader(HEADER);
        if (key == null || key.isBlank() || key.length() > 100) {
            throw new PaisaMitraException(ErrorCode.IDEMPOTENCY_KEY_REQUIRED,
                    "Send a unique Idempotency-Key header (e.g. a UUID) with every money-moving request");
        }
        // Scoped per caller: two agents can't collide (or peek at each other's responses) by reusing a key.
        String caller = SecurityContextHolder.getContext().getAuthentication().getName();
        String redisKey = "idem:" + caller + ":" + key;
        String fingerprint = sha256(request.getMethod() + " " + request.getRequestURI() + " "
                + json.writeValueAsString(requestBody(joinPoint)));

        Boolean acquired = redis.opsForValue().setIfAbsent(redisKey,
                json.writeValueAsString(IdempotencyRecord.inProgress(fingerprint)), inProgressTtl);
        if (!Boolean.TRUE.equals(acquired)) {
            return replayOrReject(redisKey, fingerprint);
        }

        try {
            Object result = joinPoint.proceed();
            ResponseEntity<?> response = (ResponseEntity<?>) result;
            store(redisKey, IdempotencyRecord.completed(fingerprint, response.getStatusCode().value(),
                    json.writeValueAsString(response.getBody())));
            return result;
        } catch (PaisaMitraException e) {
            if (isTransient(e.code())) {
                redis.delete(redisKey);
            } else {   // deterministic business outcome (e.g. INSUFFICIENT_FLOAT): replay it on retry
                store(redisKey, IdempotencyRecord.failed(fingerprint, e.code().name(), e.getMessage(), e.properties()));
            }
            throw e;
        } catch (Throwable t) {
            redis.delete(redisKey);   // unexpected error: let the client retry
            throw t;
        }
    }

    private Object replayOrReject(String redisKey, String fingerprint) {
        String stored = redis.opsForValue().get(redisKey);
        if (stored == null) {   // the in-progress marker expired between our SET and GET: treat as in progress
            throw inProgress();
        }
        IdempotencyRecord record = json.readValue(stored, IdempotencyRecord.class);
        if (!record.fingerprint().equals(fingerprint)) {
            throw new PaisaMitraException(ErrorCode.IDEMPOTENCY_KEY_REUSED,
                    "This Idempotency-Key was already used for a different request");
        }
        return switch (record.state()) {
            case IN_PROGRESS -> throw inProgress();
            case COMPLETED -> ResponseEntity.status(record.status())
                    .header(REPLAYED_HEADER, "true")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(record.body());
            case FAILED -> throw new PaisaMitraException(ErrorCode.valueOf(record.errorCode()), record.errorDetail(),
                    record.errorProperties() == null ? Map.of() : record.errorProperties());
        };
    }

    private void store(String redisKey, IdempotencyRecord record) {
        redis.opsForValue().set(redisKey, json.writeValueAsString(record), completedTtl);
    }

    private static PaisaMitraException inProgress() {
        return new PaisaMitraException(ErrorCode.IDEMPOTENCY_IN_PROGRESS,
                "The original request is still being processed. Retry shortly with the same key.");
    }

    static boolean isTransient(ErrorCode code) {
        return code.httpStatus() >= 500 || code.httpStatus() == 429 || code == ErrorCode.CONCURRENT_UPDATE
                || code == ErrorCode.IDEMPOTENCY_IN_PROGRESS;
    }

    private static Object requestBody(ProceedingJoinPoint joinPoint) {
        Annotation[][] annotations = ((MethodSignature) joinPoint.getSignature()).getMethod().getParameterAnnotations();
        for (int i = 0; i < annotations.length; i++) {
            for (Annotation a : annotations[i]) {
                if (a instanceof RequestBody) {
                    return joinPoint.getArgs()[i];
                }
            }
        }
        return null;
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
