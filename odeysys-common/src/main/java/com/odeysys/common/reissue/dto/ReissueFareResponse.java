package com.odeysys.common.reissue.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.odeysys.common.reissue.dto.ReissueGraph.Graph;
import com.odeysys.common.reissue.dto.ReissueGraph.Money;

/**
 * Legacy {@code BaseFareConfirmResponseDto} (fare-confirmation) and {@code FareConfirmResponseDto} (cache-offer, with
 * the hold's {@code flightToken}). {@code flight} is the updated offer, only when the price changed.
 *
 * @param fareStatus 0 up, 1 down, 2 equal
 */
public final class ReissueFareResponse {

    private ReissueFareResponse() {
    }

    public record Check(Money oldPrice, Money currentPrice, Integer fareStatus,
                        @JsonInclude(JsonInclude.Include.NON_NULL) Graph flight) {}

    public record Hold(Money oldPrice, Money currentPrice, Integer fareStatus,
                       @JsonInclude(JsonInclude.Include.NON_NULL) Graph flight, String flightToken) {}

    public static final int UP = 0;
    public static final int DOWN = 1;
    public static final int EQUAL = 2;

    /** Legacy {@code FareStatus.fromComparison}, on the amounts as doubles. */
    public static int compare(Money oldPrice, Money newPrice) {
        double before = oldPrice.amount().doubleValue();
        double after = newPrice.amount().doubleValue();
        return after > before ? UP : after < before ? DOWN : EQUAL;
    }
}
