package com.odeysys.common.flight.repository;

import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.RedisStringCommands;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.types.Expiration;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;

/**
 * Offers of recent searches, kept on the server so later steps use the supplier's offer, not one the browser sends
 * back (legacy put the whole supplier state in the response {@code metadata} and trusted it on fare confirmation).
 * One Redis key per offer, {@code flight:offer:<offerId>}, expiring with the legacy flight token lifetime.
 */
@Slf4j
@Component
public class OfferStore {

    private static final String KEY_PREFIX = "flight:offer:";

    private final StringRedisTemplate redis;
    private final JsonMapper jsonMapper;
    private final Duration ttl;

    public OfferStore(StringRedisTemplate redis, JsonMapper jsonMapper,
                      @Value("${odeysys.flight.offer-ttl:20m}") Duration ttl) {
        this.redis = redis;
        this.jsonMapper = jsonMapper;
        this.ttl = ttl;
    }

    /**
     * @param agencyCode and {@code userId} own the offer; another agency cannot use it
     * @param upsell     the offer is a branded fare (legacy {@code isUpSellingOption}): fare confirmation keeps it as is
     */
    public record StoredOffer(String offerId, String agencyCode, int userId, FlightSearchQuery query,
                              FlightOffer offer, boolean upsell) {

        /** A search offer. */
        public StoredOffer(String offerId, String agencyCode, int userId, FlightSearchQuery query, FlightOffer offer) {
            this(offerId, agencyCode, userId, query, offer, false);
        }
    }

    /** Stores all offers in one round trip. A Redis failure is logged: the search still answers. */
    public void saveAll(Map<String, StoredOffer> offers) {
        if (offers.isEmpty()) {
            return;
        }
        try {
            Expiration expiration = Expiration.from(ttl);
            redis.executePipelined((RedisCallback<Object>) connection -> {
                for (Map.Entry<String, StoredOffer> entry : offers.entrySet()) {
                    connection.stringCommands().set(key(entry.getKey()),
                            jsonMapper.writeValueAsBytes(entry.getValue()), expiration,
                            RedisStringCommands.SetOption.upsert());
                }
                return null;
            });
        } catch (RuntimeException e) {
            log.error("[OfferStore][saveAll] {} offers not stored: {}", offers.size(), e.getMessage());
        }
    }

    /** The offer if it exists, has not expired and belongs to the agency. */
    public Optional<StoredOffer> find(String offerId, String agencyCode) {
        if (offerId == null || offerId.isBlank()) {
            return Optional.empty();
        }
        String json = redis.opsForValue().get(KEY_PREFIX + offerId);
        if (json == null) {
            return Optional.empty();
        }
        StoredOffer stored = jsonMapper.readValue(json, StoredOffer.class);
        return agencyCode != null && agencyCode.equals(stored.agencyCode()) ? Optional.of(stored) : Optional.empty();
    }

    private static byte[] key(String offerId) {
        return (KEY_PREFIX + offerId).getBytes(StandardCharsets.UTF_8);
    }
}
