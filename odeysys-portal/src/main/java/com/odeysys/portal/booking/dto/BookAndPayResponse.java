package com.odeysys.portal.booking.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * Legacy {@code BookAndPayResponse}, also for the other flows that pay a booking. {@code paymentMethodResponse} is null
 * when the wallet paid: the frontend then opens the order.
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"orderId", "bookingReference", "redirectUrl", "paymentMethodResponse"})
public record BookAndPayResponse(String orderId, String bookingReference, String redirectUrl,
                                 PaymentMethodResponse paymentMethodResponse) {
}
