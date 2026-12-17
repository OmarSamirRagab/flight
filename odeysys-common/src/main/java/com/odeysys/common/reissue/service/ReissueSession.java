package com.odeysys.common.reissue.service;

import com.odeysys.common.flight.service.QuoteSigner;
import com.odeysys.common.reissue.dto.ReissueGraph.FareMeta;
import com.odeysys.common.reissue.dto.ReissueGraph.Metadata;
import com.odeysys.common.reissue.dto.ReissueGraph.PaxFareMeta;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * The reissue session, from the reshop to the exchange (legacy {@code ReissueSessionTime} and the signature of
 * {@code ReissueOfferMetadataDto}): each offer's supplier state, deadline and real base and markup are signed with the
 * booking, so the browser can send the offer back but not change what it will cost or which booking it is for.
 */
@Component
@RequiredArgsConstructor
public class ReissueSession {

    /** The longest session, and the one used when core-services states none. */
    public static final long MAX_SECONDS = 900L;
    private static final String SCOPE = "reissue-session";

    private final QuoteSigner signer;

    /** core-services' {@code searchResultsLiveTime} when 1 to 900 seconds, else 900. */
    public static long limitSeconds(Long liveTime) {
        return liveTime != null && liveTime > 0 && liveTime <= MAX_SECONDS ? liveTime : MAX_SECONDS;
    }

    public static long now() {
        return Instant.now().getEpochSecond();
    }

    /** A zero deadline is a hold made without one: never past, as legacy's null. */
    public static boolean isPast(long expiresAt) {
        return expiresAt > 0 && expiresAt <= now();
    }

    public Metadata sign(Metadata metadata, String bookingRef, FareMeta fare, long expiresAt) {
        return metadata.signed(fare, expiresAt, signer.sign(SCOPE, "offer", fields(metadata, bookingRef, fare,
                expiresAt)));
    }

    /** False for a changed, foreign or expired offer. */
    public boolean valid(Metadata metadata, String bookingRef) {
        return metadata != null && metadata.signature() != null && signer.valid(metadata.signature(),
                metadata.expiresAt(), SCOPE, "offer", fields(metadata, bookingRef, metadata.fare(),
                        metadata.expiresAt()));
    }

    private static Object[] fields(Metadata metadata, String bookingRef, FareMeta fare, long expiresAt) {
        StringBuilder fareKey = new StringBuilder();
        if (fare != null) {
            fareKey.append(plain(fare.baseAmount())).append('|').append(plain(fare.markup()));
            int count = fare.passengers() == null ? 0 : fare.passengers().size();
            fareKey.append('|').append(count);
            if (fare.passengers() != null) {
                for (PaxFareMeta row : fare.passengers()) {
                    fareKey.append('|').append(row == null ? null : row.typeCode())
                            .append('|').append(row == null ? null : plain(row.baseAmount()))
                            .append('|').append(row == null ? null : plain(row.markup()));
                }
            }
        }
        return new Object[]{bookingRef, metadata.responseId(), metadata.offerId(), metadata.repriceRequired(),
                metadata.fareConfirmRequired(), expiresAt, fare == null ? "-" : fareKey.toString()};
    }

    /** Without trailing zeros: the browser may send 200.50 back as 200.5. */
    private static String plain(BigDecimal amount) {
        if (amount == null) {
            return null;
        }
        return amount.signum() == 0 ? "0" : amount.stripTrailingZeros().toPlainString();
    }
}
