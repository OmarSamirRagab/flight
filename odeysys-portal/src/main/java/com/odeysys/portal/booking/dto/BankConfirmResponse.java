package com.odeysys.portal.booking.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** Legacy {@code BankPaymentResponse}. */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"orderId", "bookingReference"})
public record BankConfirmResponse(String orderId, String bookingReference) {
}
