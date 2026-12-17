package com.odeysys.common.flight.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;

/**
 * Signs the prices of quoted extras, because the browser sends the chosen ones back (port of legacy
 * {@code DataSignatureService}: HMAC-SHA256, length-prefixed fields, amounts at 3 decimals). Stricter than legacy: the
 * signature also covers the flight token, the currency and the option's identity, so a price cannot be moved to another flight,
 * segment or seat (legacy signed a seat with its price only, and not even the expiry).
 */
@Slf4j
@Component
public class QuoteSigner {

    private static final String ALGORITHM = "HmacSHA256";

    private final SecretKeySpec key;
    private final Duration ttl;
    private final Clock clock;

    /**
     * @param secret empty: a random one per start (quotes are then lost on a restart, and instances need sticky
     *               sessions, as the login session does anyway). Legacy had a default secret in its source.
     */
    @Autowired
    public QuoteSigner(@Value("${odeysys.flight.signature.secret:}") String secret,
                       @Value("${odeysys.flight.offer-ttl:20m}") Duration ttl) {
        this(secret, ttl, Clock.systemUTC());
    }

    QuoteSigner(String secret, Duration ttl, Clock clock) {
        byte[] bytes;
        if (secret == null || secret.isBlank()) {
            log.info("[QuoteSigner] no odeysys.flight.signature.secret: using a random secret for this start");
            bytes = new byte[32];
            new SecureRandom().nextBytes(bytes);
        } else {
            bytes = secret.getBytes(StandardCharsets.UTF_8);
        }
        this.key = new SecretKeySpec(bytes, ALGORITHM);
        this.ttl = ttl;
        this.clock = clock;
    }

    /** What a quote is valid for: one confirmed flight, at prices in one currency. */
    public static String scope(String flightToken, String currency) {
        return flightToken + "|" + currency;
    }

    /** Epoch seconds, as legacy. */
    public long expiresAt() {
        return clock.instant().plus(ttl).getEpochSecond();
    }

    /** @param fields strings, numbers and booleans; null counts as an empty string */
    public String sign(String scope, String kind, Object... fields) {
        StringBuilder data = new StringBuilder();
        append(data, scope);
        append(data, kind);
        for (Object field : fields) {
            append(data, field);
        }
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(mac.doFinal(data.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Cannot sign a quote", e);
        }
    }

    public boolean valid(String signature, long expiresAt, String scope, String kind, Object... fields) {
        return signature != null && expiresAt > clock.instant().getEpochSecond()
                && MessageDigest.isEqual(signature.getBytes(StandardCharsets.UTF_8),
                sign(scope, kind, fields).getBytes(StandardCharsets.UTF_8));
    }

    private static void append(StringBuilder data, Object field) {
        String text = switch (field) {
            case null -> "";
            case Double d -> BigDecimal.valueOf(d).setScale(3, RoundingMode.HALF_UP).toPlainString();
            default -> field.toString();
        };
        data.append(text.length()).append(':').append(text);
    }
}
