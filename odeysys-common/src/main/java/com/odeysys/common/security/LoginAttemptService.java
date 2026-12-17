package com.odeysys.common.security;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Failed-login counter in Redis, shared with the legacy apps (same key {@code locked_user:<userId>}, value = count
 * as a string). A user is locked while the count is at least {@code maxAttempts}; the key expires
 * {@code lockTime lockUnit} after the first failure, which unlocks the user.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LoginAttemptService {

    static final String KEY_PREFIX = "locked_user:";
    /** Counter of OTP resends, only written by the legacy apps. */
    static final String RESEND_OTP_KEY_PREFIX = "resend_otp_user:";

    private final StringRedisTemplate redis;
    private final LoginAttemptProperties properties;

    public boolean isLocked(int userId) {
        return attempts(userId) >= properties.maxAttempts();
    }

    /** Records a failure and returns the new count (it stops growing once the user is locked, like legacy). */
    public int recordFailure(int userId) {
        String key = KEY_PREFIX + userId;
        int current = attempts(userId);
        if (current >= properties.maxAttempts()) {
            return current;
        }
        try {
            Long count = redis.opsForValue().increment(key);
            if (current == 0) {
                // TTL only on the first failure: the lock window starts there, as in legacy.
                redis.expire(key, properties.lockTime(), properties.lockUnit());
            }
            return count == null ? current + 1 : count.intValue();
        } catch (DataAccessException e) {
            throw new LoginLockStoreUnavailableException(e);
        }
    }

    public void reset(int userId) {
        try {
            redis.delete(KEY_PREFIX + userId);
        } catch (DataAccessException e) {
            throw new LoginLockStoreUnavailableException(e);
        }
    }

    /** Unlock by an administrator: also clears the legacy OTP resend counter. */
    public void unlock(int userId) {
        try {
            redis.delete(List.of(KEY_PREFIX + userId, RESEND_OTP_KEY_PREFIX + userId));
        } catch (DataAccessException e) {
            throw new LoginLockStoreUnavailableException(e);
        }
    }

    public int maxAttempts() {
        return properties.maxAttempts();
    }

    private int attempts(int userId) {
        String value;
        try {
            value = redis.opsForValue().get(KEY_PREFIX + userId);
        } catch (DataAccessException e) {
            throw new LoginLockStoreUnavailableException(e);
        }
        if (value == null) {
            return 0;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            // Legacy behaviour: an unreadable counter disables locking for that user rather than blocking login.
            log.error("[LoginAttemptService][attempts] unreadable counter for user {}", userId);
            return 0;
        }
    }

    /** Redis is down: legacy refuses the login with "ERROR:547 ...". */
    public static class LoginLockStoreUnavailableException extends RuntimeException {
        public LoginLockStoreUnavailableException(Throwable cause) {
            super("Login lock store (Redis) unavailable", cause);
        }
    }
}
