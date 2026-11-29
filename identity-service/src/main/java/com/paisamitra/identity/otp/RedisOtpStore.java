package com.paisamitra.identity.otp;

import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

/** {@link OtpStore} on Redis; all logic that must be atomic lives in the Lua scripts under resources/redis. */
@Component
public class RedisOtpStore implements OtpStore {

    private static final RedisScript<Long> SAVE =
            RedisScript.of(new ClassPathResource("redis/otp-save.lua"), Long.class);
    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> VERIFY =
            RedisScript.of(new ClassPathResource("redis/otp-verify.lua"), List.class);

    private final StringRedisTemplate redis;

    public RedisOtpStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public void save(OtpKey key, String mac, Duration ttl, Duration stateTtl) {
        redis.execute(SAVE, List.of(key.redisKey(), key.stateKey()),
                mac, String.valueOf(ttl.toMillis()), String.valueOf(stateTtl.toMillis()));
    }

    @Override
    public VerifyOutcome verify(OtpKey key, String candidateMac, int maxAttempts, Duration stateTtl) {
        List<?> result = redis.execute(VERIFY, List.of(key.redisKey(), key.stateKey()),
                candidateMac, String.valueOf(maxAttempts), String.valueOf(stateTtl.toMillis()));
        if (result == null || result.size() != 2) {
            throw new IllegalStateException("Unexpected OTP verify result: " + result);
        }
        return new VerifyOutcome(Status.valueOf(String.valueOf(result.get(0))),
                Integer.parseInt(String.valueOf(result.get(1))));
    }
}
