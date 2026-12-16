package com.odeysys.portal.booking.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * {@code POST /v2/bookingDetails2/pay-after-hold} body (legacy {@code PayAfterHoldRequest}); also, with only
 * {@code flightId}, the body of {@code fare-confirm-for-pay-after-hold}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PayAfterHoldRequest(Long flightId, BookAndPayRequest.PaymentChoice paymentMethod, String returnUrl,
                                  String cancelUrl) {
}
