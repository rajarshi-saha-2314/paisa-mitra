package com.paisamitra.identity.ratelimit;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

/** Small Redis-backed limits shared by OTP sends and customer lookups. */
@Component
public class RedisRateLimiter {

    /**
     * Fixed-window counter. INCR and the first PEXPIRE run as ONE atomic script: done as two separate calls,
     * a crash in between would leave a counter with no TTL that blocks the user forever.
     */
    private static final RedisScript<Long> INCREMENT_WITH_WINDOW = RedisScript.of("""
            local count = redis.call('INCR', KEYS[1])
            if count == 1 then
              redis.call('PEXPIRE', KEYS[1], ARGV[1])
            end
            return count
            """, Long.class);

    private final StringRedisTemplate redis;

    public RedisRateLimiter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** @return true if this call is within {@code limit} calls per {@code window} for {@code key} */
    public boolean tryAcquire(String key, int limit, Duration window) {
        Long count = redis.execute(INCREMENT_WITH_WINDOW, List.of(key), String.valueOf(window.toMillis()));
        return count != null && count <= limit;
    }

    /** @return true if no cooldown was running (and one has now started); false while it is still running */
    public boolean tryStartCooldown(String key, Duration cooldown) {
        return Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key, "1", cooldown));
    }
}
