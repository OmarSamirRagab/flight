package com.odeysys.portal.booking.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.odeysys.common.flight.offer.Money;
import com.odeysys.common.flight.offer.OffersResponse;
import com.odeysys.common.flight.service.SelectedExtrasService.RepricedPassenger;

import java.util.List;

/**
 * Legacy {@code BaseFareConfirmResponseDto} of the fare recheck.
 *
 * @param fareStatus                    0 up, 1 down, 2 equal (legacy {@code FareStatus})
 * @param flight                        the re-priced offer as a search result, only when the price changed
 * @param passengerFareCheckAncillaries the new prices of the chosen bags and meals, only when the supplier
 *                                      changed the fare or an extra
 */
public record FareRecheckResponse(
        Money oldPrice,
        Money currentPrice,
        Integer fareStatus,
        @JsonInclude(JsonInclude.Include.NON_NULL) OffersResponse flight,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<RepricedPassenger> passengerFareCheckAncillaries) {
}
