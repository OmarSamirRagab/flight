package com.odeysys.portal.booking.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * {@code POST /v2/booking/save-book-and-hold} body (legacy {@code BookAndHoldDTO}): the passengers as on add-pax and
 * whether the supplier sends its booking e-mail.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record BookAndHoldRequest(List<PassengerData> passengers, boolean sendBookingConfirmationEmail) {
}
