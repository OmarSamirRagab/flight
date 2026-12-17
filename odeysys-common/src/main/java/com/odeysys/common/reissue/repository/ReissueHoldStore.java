package com.odeysys.common.reissue.repository;

import com.odeysys.common.reissue.dto.ReissueGraph.Graph;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * The server side of the reissue steps (legacy {@code ReissueHeldOfferService} and its Redis entries):
 * <ul>
 *   <li>the priced search results of a booking and user, {@code reissue:search:<bookingRef>:<userId>}, so the offer
 *       held is the one the server priced, not the copy the browser sends back;</li>
 *   <li>the held offer behind a reissue {@code flightToken}, {@code reissue:hold:<token>}: an opaque random value
 *       instead of legacy's JWT, expiring with the lock.</li>
 * </ul>
 */
@Slf4j
@Component
public class ReissueHoldStore {

    static final String SEARCH_PREFIX = "reissue:search:";
    static final String HOLD_PREFIX = "reissue:hold:";

    private final StringRedisTemplate redis;
    private final JsonMapper jsonMapper;
    private final Duration ttl;
    private final SecureRandom random = new SecureRandom();

    public ReissueHoldStore(StringRedisTemplate redis, JsonMapper jsonMapper,
                            @Value("${odeysys.portal.reissue.lock-ttl:20m}") Duration ttl) {
        this.redis = redis;
        this.jsonMapper = jsonMapper;
        this.ttl = ttl;
    }

    /**
     * Legacy {@code ReissueHeldOffer}. {@code responseId} and {@code selectedOfferId} are the reshop's pair, written
     * once: every reprice is addressed with them.
     *
     * @param expiresAt the search session's deadline, epoch seconds
     */
    public record HeldOffer(String bookingRef, String userId, String holdId, Graph selectedOffer, String responseId,
                            String selectedOfferId, boolean repriceRequired, long expiresAt) {

        public HeldOffer withSelectedOffer(Graph value) {
            return new HeldOffer(bookingRef, userId, holdId, value, responseId, selectedOfferId, repriceRequired,
                    expiresAt);
        }
    }

    public void saveSearch(String bookingRef, String userId, Graph graph, long seconds) {
        redis.opsForValue().set(SEARCH_PREFIX + bookingRef + ":" + userId, jsonMapper.writeValueAsString(graph),
                Duration.ofSeconds(seconds));
    }

    public Optional<Graph> search(String bookingRef, String userId) {
        return read(SEARCH_PREFIX + bookingRef + ":" + userId, Graph.class);
    }

    /** Stores the held offer; the caller already holds the lock for its hold id. @return its token */
    public String hold(HeldOffer held) {
        byte[] bytes = new byte[24];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        redis.opsForValue().set(HOLD_PREFIX + token, jsonMapper.writeValueAsString(held), ttl);
        return token;
    }

    /** The held offer, empty when the token is unknown, expired or used. */
    public Optional<HeldOffer> read(String token) {
        return token == null || token.isBlank() ? Optional.empty() : read(HOLD_PREFIX + token.trim(), HeldOffer.class);
    }

    /** Replaces the held offer, keeping the time it has left; never re-creates an expired one. */
    public boolean update(String token, HeldOffer held) {
        String key = HOLD_PREFIX + token.trim();
        Long remainingMs = redis.getExpire(key, TimeUnit.MILLISECONDS);
        if (remainingMs == null || remainingMs <= 0) {
            return false;
        }
        return Boolean.TRUE.equals(redis.opsForValue().setIfPresent(key, jsonMapper.writeValueAsString(held),
                Duration.ofMillis(remainingMs)));
    }

    /** @return whether this call deleted the held offer: only one request can use it up */
    public boolean delete(String token) {
        return token != null && Boolean.TRUE.equals(redis.delete(HOLD_PREFIX + token.trim()));
    }

    private <T> Optional<T> read(String key, Class<T> type) {
        String json = redis.opsForValue().get(key);
        if (json == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(jsonMapper.readValue(json, type));
        } catch (JacksonException e) {
            log.error("[ReissueHoldStore][read] {} unreadable: {}", key.startsWith(HOLD_PREFIX) ? "held offer"
                    : "search", e.getOriginalMessage());
            return Optional.empty();
        }
    }
}
