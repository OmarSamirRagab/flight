package com.odeysys.portal.flight.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record UpsellingResponse(boolean upsellingSupported, OffersResponse upsellingOffers) {
}
