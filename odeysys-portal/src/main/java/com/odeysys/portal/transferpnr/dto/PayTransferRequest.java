package com.odeysys.portal.transferpnr.dto;

import com.odeysys.portal.booking.dto.BookAndPayRequest;

/** Legacy {@code PayTransferPnrRequest}: the fields of {@code ProcessMakePaymentRequest} the frontend sends. */
public record PayTransferRequest(BookAndPayRequest.PaymentChoice paymentMethod, String returnUrl, String cancelUrl) {
}
