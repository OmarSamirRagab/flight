package com.odeysys.portal.topup.dto;

/** Legacy {@code TopUpResponseDto} (superclass fields first). */
public record FawryResult(int statusCode, String message, String referenceNo, String transactionId, double amount,
                          String currency, String paymentGatewayReferenceNumber, String redirectUrl) {
}
