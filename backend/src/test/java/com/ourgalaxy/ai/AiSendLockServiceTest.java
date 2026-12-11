package com.ourgalaxy.ai;

import com.ourgalaxy.common.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@ActiveProfiles("test")
class AiSendLockServiceTest {

    private static final long TEST_USER_ID = 9_999_001L;

    @Autowired
    private AiSendLockService lockService;

    @Autowired
    private StringRedisTemplate redisTemplate;

    private static String key(long userId) {
        return "ai:send:lock:" + userId;
    }

    @Test
    void shouldRejectConcurrentLockForSameUser() {
        long userId = TEST_USER_ID;
        redisTemplate.delete(key(userId));
        String token = lockService.tryLock(userId);
        try {
            assertNotNull(token, "first acquire should succeed");
            assertNull(lockService.tryLock(userId), "second acquire should be rejected");
            assertThrows(BusinessException.class, () -> lockService.acquireOrFail(userId));
        } finally {
            lockService.unlock(userId, token);
            redisTemplate.delete(key(userId));
        }
    }

    @Test
    void shouldAllowDifferentUsersToLockIndependently() {
        long first = TEST_USER_ID + 1;
        long second = TEST_USER_ID + 2;
        redisTemplate.delete(key(first));
        redisTemplate.delete(key(second));
        String firstToken = lockService.tryLock(first);
        String secondToken = lockService.tryLock(second);
        try {
            assertNotNull(firstToken);
            assertNotNull(secondToken);
        } finally {
            lockService.unlock(first, firstToken);
            lockService.unlock(second, secondToken);
            redisTemplate.delete(key(first));
            redisTemplate.delete(key(second));
        }
    }

    @Test
    void shouldReleaseLockAndLeaveNoKeyBehind() {
        long userId = TEST_USER_ID + 3;
        redisTemplate.delete(key(userId));
        String token = lockService.tryLock(userId);
        try {
            assertNotNull(token);
            assertTrue(redisTemplate.hasKey(key(userId)), "lock key should exist while held");

            lockService.unlock(userId, token);
            assertFalse(redisTemplate.hasKey(key(userId)), "lock key should be removed after unlock");
        } finally {
            redisTemplate.delete(key(userId));
        }
    }

    @Test
    void shouldNotReleaseLockHeldByAnotherToken() {
        long userId = TEST_USER_ID + 4;
        redisTemplate.delete(key(userId));
        String token = lockService.tryLock(userId);
        try {
            assertNotNull(token);
            // 错误的令牌不能解锁，否则会误删其它会话持有的锁。
            lockService.unlock(userId, "wrong-token");
            assertTrue(redisTemplate.hasKey(key(userId)), "lock should survive a mismatched unlock");
        } finally {
            lockService.unlock(userId, token);
            redisTemplate.delete(key(userId));
        }
    }

    @Test
    void shouldAllowReacquireAfterUnlock() {
        long userId = TEST_USER_ID + 5;
        redisTemplate.delete(key(userId));
        String token = lockService.tryLock(userId);
        assertNotNull(token);
        lockService.unlock(userId, token);

        String again = lockService.tryLock(userId);
        assertNotNull(again, "lock should be acquirable again after release");
        lockService.unlock(userId, again);
        redisTemplate.delete(key(userId));
    }
}
