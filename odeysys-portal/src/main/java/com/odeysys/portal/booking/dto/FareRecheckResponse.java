package com.odeysys.portal.booking.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.odeysys.portal.flight.dto.Money;
import com.odeysys.portal.flight.dto.OffersResponse;

import java.util.List;

/**
 * Legacy {@code BaseFareConfirmResponseDto} of the fare recheck.
 *
 * @param fareStatus                    0 up, 1 down, 2 equal (legacy {@code FareStatus})
 * @param flight                        the re-priced offer as a search result, only when the price changed
 * @param passengerFareCheckAncillaries the supplier's new ancillary prices; null until ancillaries are ported
 */
public record FareRecheckResponse(
        Money oldPrice,
        Money currentPrice,
        Integer fareStatus,
        @JsonInclude(JsonInclude.Include.NON_NULL) OffersResponse flight,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<Object> passengerFareCheckAncillaries) {
}
