package com.odeysys.common.reissue.repository;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * The per-booking reissue lock in Redis, shared with legacy {@code BookingActionLockService}: key
 * {@code lock:REISSUE:<bookingRef>}, value {@code userId|holdId[|COMMITTING]}, TTL {@code jwt.expiration.minutes}
 * (legacy default 20). Another user is refused; a token with an older hold id is stale; while committing not even the
 * same user may replace the hold. A booking being reissued in legacy is therefore locked here too, and the other way
 * round.
 */
@Component
public class ReissueLockStore {

    static final String KEY_PREFIX = "lock:REISSUE:";
    private static final String COMMITTING = "COMMITTING";

    private final StringRedisTemplate redis;
    private final Duration ttl;

    public ReissueLockStore(StringRedisTemplate redis,
                            @Value("${odeysys.portal.reissue.lock-ttl:20m}") Duration ttl) {
        this.redis = redis;
        this.ttl = ttl;
    }

    /** Who holds a lock; {@code holdId} names the current held offer. */
    public record Owner(String userId, String holdId, boolean committing) {

        public static Owner fresh(String userId) {
            return new Owner(userId, UUID.randomUUID().toString(), false);
        }

        static Owner parse(String stored) {
            if (stored == null || stored.isBlank()) {
                return null;
            }
            String[] parts = stored.split("\\|", -1);
            if (parts[0].isBlank()) {
                return null;
            }
            return new Owner(parts[0], parts.length > 1 ? parts[1] : "",
                    parts.length > 2 && COMMITTING.equals(parts[2]));
        }

        String stored() {
            return userId + "|" + holdId + (committing ? "|" + COMMITTING : "");
        }

        public boolean sameHold(Owner other) {
            return other != null && userId.equals(other.userId) && holdId.equals(other.holdId);
        }

        Owner committing(boolean value) {
            return new Owner(userId, holdId, value);
        }
    }

    public Owner current(String bookingRef) {
        return Owner.parse(redis.opsForValue().get(KEY_PREFIX + bookingRef));
    }

    public boolean heldByAnotherUser(String bookingRef, String userId) {
        Owner owner = current(bookingRef);
        return owner != null && !owner.userId().equals(userId);
    }

    /** Takes the lock, or replaces the same user's hold that is not committing. @return false when it is not ours */
    public boolean acquire(String bookingRef, Owner owner) {
        String key = KEY_PREFIX + bookingRef;
        String value = owner.stored();
        redis.opsForValue().setIfAbsent(key, value, ttl);
        String current = redis.opsForValue().get(key);
        if (value.equals(current)) {
            return true;
        }
        Owner holder = Owner.parse(current);
        if (holder == null || holder.userId().equals(owner.userId()) && !holder.committing()) {
            redis.opsForValue().set(key, value, ttl);
            return true;
        }
        return false;
    }

    /** Marks the hold as committing, keeping the remaining TTL. @return false for a stale hold or a duplicate request */
    public boolean markCommitting(String bookingRef, Owner owner) {
        String key = KEY_PREFIX + bookingRef;
        Owner holder = current(bookingRef);
        return owner.sameHold(holder) && !holder.committing() && setKeepingTtl(key, owner.committing(true).stored());
    }

    public void unmarkCommitting(String bookingRef, Owner owner) {
        Owner holder = current(bookingRef);
        if (owner.sameHold(holder) && holder.committing()) {
            setKeepingTtl(KEY_PREFIX + bookingRef, owner.committing(false).stored());
        }
    }

    /**
     * Before the exchange: the lock holds this hold, committing. A lock that expired meanwhile (a bank payment can
     * outlast it) is taken again. @return false when another hold has it
     */
    public boolean holdCommitting(String bookingRef, Owner owner) {
        String key = KEY_PREFIX + bookingRef;
        redis.opsForValue().setIfAbsent(key, owner.committing(true).stored(), ttl);
        Owner holder = current(bookingRef);
        if (!owner.sameHold(holder)) {
            return false;
        }
        return holder.committing() || markCommitting(bookingRef, owner);
    }

    /**
     * An exchange whose outcome is unknown: the lock stays committing without expiry, so neither app can reissue the
     * booking again until staff have checked the airline and deleted the key.
     */
    public void keepCommitting(String bookingRef, Owner owner) {
        String key = KEY_PREFIX + bookingRef;
        redis.opsForValue().set(key, owner.committing(true).stored());
    }

    /** Deletes the lock while it still holds this hold, committing or not. @return whether this call deleted it */
    public boolean release(String bookingRef, Owner owner) {
        if (bookingRef == null || owner == null) {
            return false;
        }
        boolean ours = owner.sameHold(current(bookingRef));
        if (ours) {
            redis.delete(KEY_PREFIX + bookingRef);
        }
        return ours;
    }

    private boolean setKeepingTtl(String key, String value) {
        Long remainingMs = redis.getExpire(key, TimeUnit.MILLISECONDS);
        if (remainingMs == null || remainingMs <= 0) {
            return false;
        }
        redis.opsForValue().set(key, value, Duration.ofMillis(remainingMs));
        return true;
    }
}
