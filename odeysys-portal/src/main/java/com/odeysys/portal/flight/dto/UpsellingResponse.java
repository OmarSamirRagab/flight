package com.odeysys.portal.flight.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.odeysys.common.flight.offer.OffersResponse;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record UpsellingResponse(boolean upsellingSupported, OffersResponse upsellingOffers) {
}
