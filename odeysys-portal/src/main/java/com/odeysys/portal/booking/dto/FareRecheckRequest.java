package com.odeysys.portal.booking.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * {@code POST /v2/booking/fare-recheck-book} and {@code fare-recheck-hold} body (legacy
 * {@code FareReCheckConfirmationReqDTO}). The passengers are validated like add-pax but not stored; the chosen extras in
 * their {@code flightServiceQuote} count when the server's signature on them is valid.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record FareRecheckRequest(List<PassengerData> passengers) {
}
