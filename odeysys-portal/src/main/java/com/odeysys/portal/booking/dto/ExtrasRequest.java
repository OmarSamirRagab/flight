package com.odeysys.portal.booking.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * Body of {@code POST /v2/booking/ssr-quote} and {@code /seat-map} (legacy {@code SsrServiceQuoteRequest}). The
 * frontend also sends {@code addPassengerDetailsOfferId} and {@code responseId}; the server uses the ids it stored with
 * the flight instead.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ExtrasRequest(List<PassengerData> passengers) {
}
