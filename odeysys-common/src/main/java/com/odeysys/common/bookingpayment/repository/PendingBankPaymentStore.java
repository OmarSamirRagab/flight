package com.odeysys.common.bookingpayment.repository;

import com.odeysys.common.bookingpayment.model.PendingBankPayment;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.Optional;

/**
 * Bookings waiting for their bank payment, one Redis key per transaction id. They outlive the bank's checkout (30
 * minutes at most). A Redis failure is thrown: the caller must not mistake it for a payment that does not exist.
 */
@Component
public class PendingBankPaymentStore {

    static final String KEY_PREFIX = "flight:bank-payment:";

    private final StringRedisTemplate redis;
    private final JsonMapper jsonMapper;
    private final Duration ttl;

    public PendingBankPaymentStore(StringRedisTemplate redis, JsonMapper jsonMapper,
                                   @Value("${odeysys.flight.bank-payment-ttl:60m}") Duration ttl) {
        this.redis = redis;
        this.jsonMapper = jsonMapper;
        this.ttl = ttl;
    }

    public void save(PendingBankPayment pending) {
        redis.opsForValue().set(KEY_PREFIX + pending.payment().transactionId(),
                jsonMapper.writeValueAsString(pending), ttl);
    }

    public Optional<PendingBankPayment> find(String transactionId) {
        String json = redis.opsForValue().get(KEY_PREFIX + transactionId);
        return json == null ? Optional.empty() : Optional.of(jsonMapper.readValue(json, PendingBankPayment.class));
    }

    public void delete(String transactionId) {
        redis.delete(KEY_PREFIX + transactionId);
    }
}
