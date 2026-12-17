package com.odeysys.portal.booking.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * {@code POST /v2/booking/pay-import-pnr} body (legacy {@code PayImportPnrRequest}).
 *
 * @param ticketingType 0 automatic, the only one available
 * @param returnUrl     Credit Agricole only: the page the bank sends the customer back to
 * @param cancelUrl     Credit Agricole only: the page after a cancelled payment
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PayImportPnrRequest(BookAndPayRequest.PaymentChoice paymentMethod, Integer ticketingType,
                                  boolean sendBookingConfirmationEmail, String returnUrl, String cancelUrl) {
}
