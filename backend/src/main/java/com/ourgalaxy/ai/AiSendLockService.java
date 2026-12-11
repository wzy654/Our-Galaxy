package com.ourgalaxy.ai;

import com.ourgalaxy.common.exception.BusinessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Collections;

/**
 * 基于 Redis 的分布式互斥锁，用于保证同一用户同一时刻只有一条 AI 对话在生成。
 *
 * <p>锁值使用随机令牌并设置过期时间，即使进程异常退出也能自动释放；
 * 解锁时通过 Lua 脚本比对令牌，避免误删其他会话持有的锁。</p>
 */
@Service
public class AiSendLockService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Duration LOCK_TTL = Duration.ofMinutes(2);
    private static final DefaultRedisScript<Long> RELEASE_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('GET', KEYS[1]) == ARGV[1] then "
                    + "return redis.call('DEL', KEYS[1]) else return 0 end",
            Long.class
    );

    private final StringRedisTemplate redisTemplate;

    public AiSendLockService(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /**
     * 尝试获取用户的发送锁；已被占用时返回空。
     */
    public String tryLock(Long userId) {
        String token = randomToken();
        String key = key(userId);
        Boolean acquired = redisTemplate.opsForValue().setIfAbsent(key, token, LOCK_TTL);
        return Boolean.TRUE.equals(acquired) ? token : null;
    }

    /**
     * 释放锁；只有令牌匹配时才真正删除。
     */
    public void unlock(Long userId, String token) {
        if (token == null) {
            return;
        }
        redisTemplate.execute(RELEASE_SCRIPT, Collections.singletonList(key(userId)), token);
    }

    /**
     * 校验并加锁，锁被占用时直接失败，避免同一用户的并发请求同时触发模型调用。
     */
    public String acquireOrFail(Long userId) {
        String token = tryLock(userId);
        if (token == null) {
            throw new BusinessException(HttpStatus.CONFLICT, "上一条消息还在生成，请稍候");
        }
        return token;
    }

    private static String key(Long userId) {
        return "ai:send:lock:" + userId;
    }

    private static String randomToken() {
        byte[] bytes = new byte[16];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
