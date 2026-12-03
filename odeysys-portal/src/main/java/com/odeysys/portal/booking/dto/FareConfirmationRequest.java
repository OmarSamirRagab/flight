package com.odeysys.portal.booking.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.Map;

/**
 * Body of {@code POST /v2/booking/fare-confirmation}: the search response cut to the selected offer (legacy
 * {@code FareConfirmRequestDto}). Only the offer id (the one key of {@code offers}) and the agent's on-the-fly markup
 * are read; the offer itself is taken from the server store, not from the browser's copy.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record FareConfirmationRequest(Map<String, FareConfirmationOffer> offers) {
}
