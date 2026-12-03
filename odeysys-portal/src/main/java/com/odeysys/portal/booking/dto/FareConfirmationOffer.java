package com.odeysys.portal.booking.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** The browser's copy of the selected offer; only {@code priceDetails.onFlyMarkupAmount} is read. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record FareConfirmationOffer(FareConfirmationPriceDetails priceDetails) {
}
