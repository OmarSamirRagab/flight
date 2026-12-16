package com.odeysys.portal.booking.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * {@code POST /v2/booking/book-and-pay} body (legacy {@code BookAndPayRequest}).
 *
 * @param returnUrl Credit Agricole only: the page the bank sends the customer back to
 * @param cancelUrl Credit Agricole only: the page after a cancelled payment
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record BookAndPayRequest(PaymentChoice paymentMethod, boolean sendBookingConfirmationEmail,
                                List<PassengerData> passengers, String returnUrl, String cancelUrl) {

    /**
     * The chosen payment method as the page showed it.
     *
     * @param surCharge the bank charge % shown; only compared with the current one, never charged
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PaymentChoice(Integer id, Double surCharge) {
    }
}
