package com.ourgalaxy.auth;

import com.ourgalaxy.common.exception.BusinessException;
import com.ourgalaxy.common.security.JwtProperties;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class RefreshTokenService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final DefaultRedisScript<Long> STORE_SCRIPT = new DefaultRedisScript<>(
            "redis.call('SET', KEYS[1], ARGV[1], 'EX', ARGV[2]); "
                    + "redis.call('SADD', KEYS[2], ARGV[3]); "
                    + "redis.call('EXPIRE', KEYS[2], ARGV[2]); "
                    + "return 1",
            Long.class
    );
    private static final DefaultRedisScript<String> CONSUME_SCRIPT = new DefaultRedisScript<>(
            "local value = redis.call('GET', KEYS[1]); "
                    + "if value then "
                    + "redis.call('DEL', KEYS[1]); "
                    + "redis.call('SET', KEYS[2], value, 'EX', ARGV[1]); "
                    + "return 'ACTIVE:' .. value end; "
                    + "local used = redis.call('GET', KEYS[2]); "
                    + "if used then return 'REUSED:' .. used end; "
                    + "return ''",
            String.class
    );

    private final StringRedisTemplate redisTemplate;
    private final long refreshTokenDays;

    public RefreshTokenService(StringRedisTemplate redisTemplate, JwtProperties properties) {
        this.redisTemplate = redisTemplate;
        this.refreshTokenDays = properties.refreshTokenDays();
        if (refreshTokenDays < 1 || refreshTokenDays > 90) {
            throw new IllegalStateException("app.jwt.refresh-token-days must be between 1 and 90");
        }
    }

    public IssuedRefreshToken issue(Long userId, String familyId) {
        byte[] randomBytes = new byte[32];
        SECURE_RANDOM.nextBytes(randomBytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
        String hash = hash(token);
        String value = userId + ":" + familyId;
        long ttlSeconds = Duration.ofDays(refreshTokenDays).getSeconds();
        try {
            redisTemplate.execute(
                    STORE_SCRIPT,
                    List.of(tokenKey(hash), familyKey(familyId)),
                    value,
                    Long.toString(ttlSeconds),
                    hash
            );
        } catch (RuntimeException exception) {
            throw unavailable(exception);
        }
        return new IssuedRefreshToken(token, Instant.now().plusSeconds(ttlSeconds));
    }

    public RefreshSession consume(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw unauthorized();
        }
        String hash = hash(refreshToken);
        String result;
        try {
            result = redisTemplate.execute(
                    CONSUME_SCRIPT,
                    List.of(tokenKey(hash), usedKey(hash)),
                    Long.toString(Duration.ofDays(refreshTokenDays).getSeconds())
            );
        } catch (RuntimeException exception) {
            throw unavailable(exception);
        }

        if (result == null || result.isEmpty()) {
            throw unauthorized();
        }
        if (result.startsWith("REUSED:")) {
            String[] parts = parseValue(result.substring("REUSED:".length()));
            revokeFamily(parts[1]);
            throw unauthorized();
        }
        if (!result.startsWith("ACTIVE:")) {
            throw unauthorized();
        }
        String[] parts = parseValue(result.substring("ACTIVE:".length()));
        return new RefreshSession(Long.parseLong(parts[0]), parts[1]);
    }

    public void revoke(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            return;
        }
        String hash = hash(refreshToken);
        String key = tokenKey(hash);
        try {
            String value = redisTemplate.opsForValue().get(key);
            if (value == null) {
                return;
            }
            redisTemplate.delete(key);
            String[] parts = value.split(":", 2);
            if (parts.length == 2) {
                redisTemplate.opsForSet().remove(familyKey(parts[1]), hash);
            }
        } catch (RuntimeException exception) {
            throw unavailable(exception);
        }
    }

    private void revokeFamily(String familyId) {
        String key = familyKey(familyId);
        try {
            Set<String> hashes = redisTemplate.opsForSet().members(key);
            if (hashes != null && !hashes.isEmpty()) {
                List<String> tokenKeys = hashes.stream().map(hash -> tokenKey(hash)).toList();
                redisTemplate.delete(tokenKeys);
            }
            redisTemplate.delete(key);
        } catch (RuntimeException exception) {
            throw unavailable(exception);
        }
    }

    private String[] parseValue(String value) {
        String[] parts = value.split(":", 2);
        if (parts.length != 2 || parts[1].isBlank()) {
            throw unauthorized();
        }
        return parts;
    }

    private String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private String tokenKey(String hash) {
        return "auth:refresh:" + hash;
    }

    private String usedKey(String hash) {
        return "auth:refresh:used:" + hash;
    }

    private String familyKey(String familyId) {
        return "auth:refresh:family:" + familyId;
    }

    private BusinessException unauthorized() {
        return new BusinessException(HttpStatus.UNAUTHORIZED, "登录状态已失效，请重新登录");
    }

    private BusinessException unavailable(RuntimeException exception) {
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "登录服务暂时不可用，请稍后重试");
    }

    public record IssuedRefreshToken(String token, Instant expiresAt) {
    }

    public record RefreshSession(Long userId, String familyId) {
    }
}
