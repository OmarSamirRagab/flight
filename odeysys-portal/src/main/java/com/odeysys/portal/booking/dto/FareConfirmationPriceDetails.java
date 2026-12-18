package com.odeysys.portal.booking.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.odeysys.common.flight.offer.Money;

/** @param onFlyMarkupAmount the agent's markup typed on the result page (legacy {@code agentMarkup}), optional */
@JsonIgnoreProperties(ignoreUnknown = true)
public record FareConfirmationPriceDetails(Money onFlyMarkupAmount) {
}
