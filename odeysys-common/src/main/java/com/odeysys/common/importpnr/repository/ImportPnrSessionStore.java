package com.odeysys.common.importpnr.repository;

import com.odeysys.common.importpnr.model.ImportPnrSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.Optional;

/** Imported PNRs by token, one Redis key each, readable only by the agent who imported them. */
@Slf4j
@Component
public class ImportPnrSessionStore {

    static final String KEY_PREFIX = "import-pnr:token:";

    private final StringRedisTemplate redis;
    private final JsonMapper jsonMapper;
    private final Duration ttl;

    public ImportPnrSessionStore(StringRedisTemplate redis, JsonMapper jsonMapper,
                                 @Value("${odeysys.flight.offer-ttl:20m}") Duration ttl) {
        this.redis = redis;
        this.jsonMapper = jsonMapper;
        this.ttl = ttl;
    }

    public void save(String token, ImportPnrSession session) {
        redis.opsForValue().set(KEY_PREFIX + token, jsonMapper.writeValueAsString(session), ttl);
    }

    /** @return false when the token expired or was used meanwhile: it is never created again */
    public boolean replace(String token, ImportPnrSession session) {
        return Boolean.TRUE.equals(redis.opsForValue().setIfPresent(KEY_PREFIX + token,
                jsonMapper.writeValueAsString(session), ttl));
    }

    public Optional<ImportPnrSession> find(String token, String agencyCode, int userId) {
        String json = redis.opsForValue().get(KEY_PREFIX + token);
        if (json == null) {
            return Optional.empty();
        }
        try {
            ImportPnrSession session = jsonMapper.readValue(json, ImportPnrSession.class);
            return session.flight().userId() == userId && agencyCode != null
                    && agencyCode.equals(session.flight().agencyCode()) ? Optional.of(session) : Optional.empty();
        } catch (JacksonException e) {
            log.error("[ImportPnrSessionStore][find] unreadable session: {}", e.getOriginalMessage());
            return Optional.empty();
        }
    }

    /** Uses the token up; @return true for the one request that did */
    public boolean delete(String token) {
        return Boolean.TRUE.equals(redis.delete(KEY_PREFIX + token));
    }
}
