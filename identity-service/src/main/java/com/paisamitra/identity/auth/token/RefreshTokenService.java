package com.paisamitra.identity.auth.token;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import com.paisamitra.identity.config.IdentityProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * Opaque refresh tokens with rotation and reuse detection (see resources/redis/refresh-rotate.lua).
 *
 * <p>Only SHA-256 hashes are stored: someone who can read Redis still can't use what they see.
 * A plain (unsalted, fast) hash is enough here because the token is 256 random bits: unlike a password
 * there's nothing to brute-force.
 */
@Service
public class RefreshTokenService {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);

    private static final RedisScript<Long> START_FAMILY = RedisScript.of("""
            redis.call('HSET', KEYS[2], 'userId', ARGV[1], 'revoked', '0')
            redis.call('PEXPIRE', KEYS[2], ARGV[3])
            redis.call('HSET', KEYS[1], 'userId', ARGV[1], 'familyId', ARGV[2], 'state', 'ACTIVE')
            redis.call('PEXPIRE', KEYS[1], ARGV[3])
            redis.call('SADD', KEYS[3], ARGV[2])
            redis.call('PEXPIRE', KEYS[3], ARGV[3])
            return 1
            """, Long.class);

    /** Revokes the token's family; EXISTS check so an already-expired family isn't resurrected without TTL. */
    private static final RedisScript<Long> REVOKE_FAMILY = RedisScript.of("""
            local familyId = redis.call('HGET', KEYS[1], 'familyId')
            if not familyId then return 0 end
            local familyKey = 'rtfam:' .. familyId
            if redis.call('EXISTS', familyKey) == 1 then redis.call('HSET', familyKey, 'revoked', '1') end
            return 1
            """, Long.class);

    private static final RedisScript<Long> REVOKE_ALL_FOR_USER = RedisScript.of("""
            local families = redis.call('SMEMBERS', KEYS[1])
            for _, familyId in ipairs(families) do
              local familyKey = 'rtfam:' .. familyId
              if redis.call('EXISTS', familyKey) == 1 then redis.call('HSET', familyKey, 'revoked', '1') end
            end
            redis.call('DEL', KEYS[1])
            return #families
            """, Long.class);

    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> ROTATE =
            RedisScript.of(new ClassPathResource("redis/refresh-rotate.lua"), List.class);

    private final StringRedisTemplate redis;
    private final Duration ttl;
    private final SecureRandom random = new SecureRandom();

    public RefreshTokenService(StringRedisTemplate redis, IdentityProperties props) {
        this.redis = redis;
        this.ttl = props.jwt().refreshTokenTtl();
    }

    /** New login = new token family. Returns the raw token (shown to the client once, never stored). */
    public String startFamily(UUID userId) {
        String token = newRawToken();
        String familyId = UUID.randomUUID().toString();
        redis.execute(START_FAMILY,
                List.of(tokenKey(token), "rtfam:" + familyId, "rtuser:" + userId),
                userId.toString(), familyId, String.valueOf(ttl.toMillis()));
        return token;
    }

    /** Exchanges a refresh token for a new one in the same family; any failure is a uniform 401. */
    public Rotation rotate(String rawToken) {
        String newToken = newRawToken();
        List<?> result = redis.execute(ROTATE, List.of(tokenKey(rawToken), tokenKey(newToken)),
                String.valueOf(ttl.toMillis()));
        String outcome = result == null ? "INVALID" : String.valueOf(result.get(0));
        switch (outcome) {
            case "ROTATED" -> {
                return new Rotation(UUID.fromString(String.valueOf(result.get(1))), newToken);
            }
            case "REUSED" -> log.warn("Refresh token REUSE detected for user {}: revoked token family {}",
                    result.get(1), result.get(2));
            default -> { /* INVALID or REVOKED: nothing to log */ }
        }
        // Same response for every failure: an attacker learns nothing about why.
        throw new PaisaMitraException(ErrorCode.INVALID_REFRESH_TOKEN, "Refresh token is invalid or expired");
    }

    /** Logout: revokes every token descended from the same login. Idempotent. */
    public void revokeFamily(String rawToken) {
        redis.execute(REVOKE_FAMILY, List.of(tokenKey(rawToken)));
    }

    /** E.g. after an MPIN reset: sign the user out everywhere. */
    public void revokeAllForUser(UUID userId) {
        redis.execute(REVOKE_ALL_FOR_USER, List.of("rtuser:" + userId));
    }

    public Duration ttl() {
        return ttl;
    }

    private String newRawToken() {
        byte[] bytes = new byte[32];   // 256 bits of entropy
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String tokenKey(String rawToken) {
        return "rt:" + sha256(rawToken);
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public record Rotation(UUID userId, String newToken) {
        @Override
        public String toString() {
            return "Rotation[userId=" + userId + ", newToken=***]";
        }
    }
}
