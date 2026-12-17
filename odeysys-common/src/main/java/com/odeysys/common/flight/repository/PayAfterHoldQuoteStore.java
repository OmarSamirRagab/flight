package com.odeysys.common.flight.repository;

import com.odeysys.common.flight.model.FlightOffer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;

/**
 * The price a held booking was quoted for payment, by an opaque token (header {@code FlightToken} of
 * {@code pay-after-hold}; legacy stored the re-priced flight option under a flight token). Owner-checked on every read;
 * a token is used once.
 */
@Slf4j
@Component
public class PayAfterHoldQuoteStore {

    static final String KEY_PREFIX = "flight:pay-after-hold:";
    private static final SecureRandom RANDOM = new SecureRandom();

    /** @param offer the booking re-priced; @param agentMarkup the agent's markup the booking was held with */
    public record Quote(int userId, String agencyCode, long flightBookId, FlightOffer offer, BigDecimal agentMarkup) {
    }

    private final StringRedisTemplate redis;
    private final JsonMapper jsonMapper;
    private final Duration ttl;

    public PayAfterHoldQuoteStore(StringRedisTemplate redis, JsonMapper jsonMapper,
                                  @Value("${odeysys.flight.offer-ttl:20m}") Duration ttl) {
        this.redis = redis;
        this.jsonMapper = jsonMapper;
        this.ttl = ttl;
    }

    /** @return the new token */
    public String save(Quote quote) {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        redis.opsForValue().set(KEY_PREFIX + token, jsonMapper.writeValueAsString(quote), ttl);
        return token;
    }

    public Optional<Quote> find(String token, String agencyCode, int userId) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        String json = redis.opsForValue().get(KEY_PREFIX + token.trim());
        if (json == null) {
            return Optional.empty();
        }
        Quote quote;
        try {
            quote = jsonMapper.readValue(json, Quote.class);
        } catch (JacksonException e) {
            log.error("[PayAfterHoldQuoteStore][find] unreadable quote: {}", e.getOriginalMessage());
            return Optional.empty();
        }
        return quote.userId() == userId && agencyCode != null && agencyCode.equals(quote.agencyCode())
                ? Optional.of(quote) : Optional.empty();
    }

    /** Deletes an owned quote; @return whether this call deleted it (only one request can use a quote) */
    public boolean use(String token, String agencyCode, int userId) {
        return find(token, agencyCode, userId).isPresent()
                && Boolean.TRUE.equals(redis.delete(KEY_PREFIX + token.trim()));
    }
}
