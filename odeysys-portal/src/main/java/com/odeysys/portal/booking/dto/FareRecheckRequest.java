package com.odeysys.portal.booking.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * {@code POST /v2/booking/fare-recheck-book} and {@code fare-recheck-hold} body (legacy
 * {@code FareReCheckConfirmationReqDTO}). The passengers are validated like add-pax but not stored; the prices in their
 * {@code flightServiceQuote} are never read (the server prices from its own copy of the offer).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record FareRecheckRequest(List<PassengerData> passengers) {
}
