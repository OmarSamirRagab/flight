package com.odeysys.common.reissue.service;

import com.odeysys.common.flight.service.QuoteSigner;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;

/**
 * The search context eligibility hands the browser and search reads back (legacy {@code ReissueSearchContext} in a
 * one-day JWT): signed, because nothing is stored in between and the browser must not lift
 * {@code allJourneysRequired}. Here an HMAC with the flight signature secret; a legacy token does not verify here.
 */
@Component
@RequiredArgsConstructor
public class ReissueSearchMetadata {

    static final Duration LIFETIME = Duration.ofDays(1);
    private static final String SCOPE = "reissue-search";

    private final QuoteSigner signer;
    private final JsonMapper jsonMapper;
    private final Clock clock = Clock.systemUTC();

    /** @param responseId core-services' journey state from eligibility, passed on to the reshop unread */
    public record Context(String bookingRef, boolean allJourneysRequired, boolean allPassengersRequired,
                          String responseId, long expiresAt) {}

    private record Signed(Context context, String signature) {}

    public String issue(String bookingRef, boolean allJourneysRequired, boolean allPassengersRequired,
                        String responseId) {
        Context context = new Context(bookingRef, allJourneysRequired, allPassengersRequired, responseId,
                clock.instant().plus(LIFETIME).getEpochSecond());
        String json = jsonMapper.writeValueAsString(new Signed(context, sign(context)));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    /** The context when the value is ours, unchanged, unexpired and for this booking. */
    public Optional<Context> read(String metadata, String bookingRef) {
        if (metadata == null || metadata.isBlank()) {
            return Optional.empty();
        }
        Signed signed;
        try {
            signed = jsonMapper.readValue(new String(Base64.getUrlDecoder().decode(metadata.trim()),
                    StandardCharsets.UTF_8), Signed.class);
        } catch (IllegalArgumentException | JacksonException e) {
            return Optional.empty();
        }
        Context context = signed == null ? null : signed.context();
        if (context == null || !bookingRef.equals(context.bookingRef())
                || !signer.valid(signed.signature(), context.expiresAt(), SCOPE, "context", context.bookingRef(),
                context.allJourneysRequired(), context.allPassengersRequired(), context.responseId(),
                context.expiresAt())) {
            return Optional.empty();
        }
        return Optional.of(context);
    }

    private String sign(Context context) {
        return signer.sign(SCOPE, "context", context.bookingRef(), context.allJourneysRequired(),
                context.allPassengersRequired(), context.responseId(), context.expiresAt());
    }
}
