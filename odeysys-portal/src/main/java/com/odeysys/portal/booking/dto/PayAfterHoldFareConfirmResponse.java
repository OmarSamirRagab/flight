package com.odeysys.portal.booking.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.odeysys.common.flight.offer.Money;
import com.odeysys.common.flight.offer.OffersResponse;

import java.util.List;

/**
 * Legacy {@code PayAfterHoldFareConfirmResponseDto} (fields of {@code BaseFareConfirmResponseDto}, then
 * {@code FareConfirmResponseDto}, then its own).
 *
 * @param fareStatus           0 up, 1 down, 2 equal
 * @param flight               the re-priced booking as a search result, only when the price changed
 * @param flightToken          the quote to pay (header {@code FlightToken} of {@code pay-after-hold})
 * @param totalAmountAfterHold what the agency pays: the current price without the agency and agent markups
 */
public record PayAfterHoldFareConfirmResponse(
        Money oldPrice,
        Money currentPrice,
        Integer fareStatus,
        @JsonInclude(JsonInclude.Include.NON_NULL) OffersResponse flight,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<Object> passengerFareCheckAncillaries,
        String flightToken,
        Money totalAmountAfterHold) {
}
