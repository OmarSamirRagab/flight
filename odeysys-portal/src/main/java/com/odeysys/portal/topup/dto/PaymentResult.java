package com.odeysys.portal.topup.dto;

/** Legacy {@code TopUpPaymentResponse}; amount is {@code String.valueOf(double)}. */
public record PaymentResult(String referenceNo, String amount, String transactionId, String status) {
    public static PaymentResult empty() {
        return new PaymentResult(null, null, null, null);
    }
}
