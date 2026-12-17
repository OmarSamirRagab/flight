package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.error.exception.ConflictException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * One void, refund or refund approval of a booking at a time, in both applications: the key is the one legacy
 * {@code IdempotencyService} takes. Unlike legacy, the key always expires (it was set and given its expiry in two
 * steps) and only its owner removes it.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RefundLock {

    /** Legacy {@code REFUND_REQUEST_LOCK_KEY_PREFIX}. */
    static final String KEY_PREFIX = "refund:lock:";
    /** Longer than the longest supplier call ({@code AfterSalesClient.ACTION_TIMEOUT_MS}). */
    static final Duration EXPIRY = Duration.ofSeconds(300);
    static final String ALREADY_IN_PROGRESS =
            "A refund for this booking is already pending, in progress, or completed.";
    static final RedisScript<Long> RELEASE = RedisScript.of(
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end",
            Long.class);

    private final StringRedisTemplate redis;

    /** Runs the action under the booking's lock; without Redis nothing runs. */
    public <T> T withLock(String bookingRef, Supplier<T> action) {
        String key = KEY_PREFIX + bookingRef;
        String token = UUID.randomUUID().toString();
        if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key, token, EXPIRY))) {
            throw new ConflictException(ALREADY_IN_PROGRESS);
        }
        try {
            return action.get();
        } finally {
            try {
                redis.execute(RELEASE, List.of(key), token);
            } catch (RuntimeException e) {
                log.error("[RefundLock][withLock] {} not released, it expires in {}", key, EXPIRY, e);
            }
        }
    }
}
