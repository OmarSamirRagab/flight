package com.odeysys.common.flight.repository;

import com.odeysys.common.flight.model.ConfirmedFlight;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Fare-confirmed flights by flight token, one Redis key per token ({@code flight:token:<token>}) expiring with the
 * offer lifetime. The token is an opaque random value; the owner (agency and user) is checked on every read, so a
 * token alone is not enough to use or delete someone else's flight. Replaces the legacy JWT flight token.
 */
@Slf4j
@Component
public class FlightTokenStore {

    static final String KEY_PREFIX = "flight:token:";

    private final StringRedisTemplate redis;
    private final JsonMapper jsonMapper;
    private final Duration ttl;

    public FlightTokenStore(StringRedisTemplate redis, JsonMapper jsonMapper,
                            @Value("${odeysys.flight.offer-ttl:20m}") Duration ttl) {
        this.redis = redis;
        this.jsonMapper = jsonMapper;
        this.ttl = ttl;
    }

    /** Stores the flight; a Redis failure is thrown, the agent cannot book without it. */
    public void save(String token, ConfirmedFlight flight) {
        redis.opsForValue().set(KEY_PREFIX + token, jsonMapper.writeValueAsString(flight), ttl);
    }

    /** The flight if the token exists, has not expired and belongs to this agency and user. */
    public Optional<ConfirmedFlight> find(String token, String agencyCode, int userId) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        String json = redis.opsForValue().get(KEY_PREFIX + token);
        if (json == null) {
            return Optional.empty();
        }
        ConfirmedFlight flight;
        try {
            flight = jsonMapper.readValue(json, ConfirmedFlight.class);
        } catch (JacksonException e) {
            log.error("[FlightTokenStore][find] unreadable flight: {}", e.getOriginalMessage());
            return Optional.empty();
        }
        return flight.userId() == userId && agencyCode != null && agencyCode.equals(flight.agencyCode())
                ? Optional.of(flight) : Optional.empty();
    }

    /**
     * Replaces the stored flight of a token this agency and user own, keeping the time it has left (the token does not
     * live longer because a passenger step ran). @return false when the token is unknown, expired or not theirs
     */
    public boolean update(String token, ConfirmedFlight flight, String agencyCode, int userId) {
        if (find(token, agencyCode, userId).isEmpty()) {
            return false;
        }
        String key = KEY_PREFIX + token;
        Long remainingMs = redis.getExpire(key, TimeUnit.MILLISECONDS);
        if (remainingMs == null || remainingMs <= 0) {
            return false;
        }
        // SET XX PX: never re-creates a key that expired in between.
        return Boolean.TRUE.equals(redis.opsForValue().setIfPresent(key, jsonMapper.writeValueAsString(flight),
                Duration.ofMillis(remainingMs)));
    }

    /** Deletes the flight when it belongs to this agency and user; @return whether it was deleted */
    public boolean delete(String token, String agencyCode, int userId) {
        if (find(token, agencyCode, userId).isEmpty()) {
            return false;
        }
        return Boolean.TRUE.equals(redis.delete(KEY_PREFIX + token));
    }
}
