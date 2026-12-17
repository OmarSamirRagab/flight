package com.odeysys.admin.common.web;

import com.odeysys.common.error.exception.BadRequestException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Refuses a request that was sent twice, e.g. by a double click. The frontend makes a new {@code Idempotency-Key} for
 * every attempt, so a request that failed can be sent again.
 */
@Component
@RequiredArgsConstructor
public class RepeatedRequests {

    static final String REPEATED = "This request has already been sent.";

    private static final String PREFIX = "admin:idempotency:";
    private static final Duration REMEMBERED = Duration.ofMinutes(1);

    private final StringRedisTemplate redis;

    /** Nothing is checked without a key. */
    public void refuseRepeated(String key) {
        if (key != null && !key.isBlank()
                && Boolean.FALSE.equals(redis.opsForValue().setIfAbsent(PREFIX + key, "1", REMEMBERED))) {
            throw new BadRequestException(REPEATED);
        }
    }
}
