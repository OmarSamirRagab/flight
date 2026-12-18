package com.odeysys.portal.booking.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.odeysys.common.flight.offer.Money;
import com.odeysys.common.flight.offer.OffersResponse;

import java.util.List;

/**
 * Legacy {@code FareConfirmResponseDto} (fields of {@code BaseFareConfirmResponseDto} first).
 *
 * @param fareStatus  0 up, 1 down, 2 equal (legacy {@code FareStatus})
 * @param flight      the confirmed offer as a search result, only when the price changed
 * @param passengerFareCheckAncillaries never set by the portal fare confirmation (legacy too)
 * @param flightToken opaque token of the confirmed flight (header {@code FlightToken} of the next steps)
 */
public record FareConfirmationResponse(
        Money oldPrice,
        Money currentPrice,
        Integer fareStatus,
        @JsonInclude(JsonInclude.Include.NON_NULL) OffersResponse flight,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<Object> passengerFareCheckAncillaries,
        String flightToken) {
}
