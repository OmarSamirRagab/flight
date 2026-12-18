package com.odeysys.admin.topup.dto;

/**
 * What Fawry says of a payment (legacy {@code PaymentStatusResponseDto}).
 *
 * @param paymentRefNumber  Fawry's reference
 * @param errorMessage      always null, as legacy: a failed check is an error answer
 * @param merchantRefNumber our reference at Fawry
 * @param statusChanged     the top-up has another status now
 */
public record PaymentStatus(String orderStatus, String paymentRefNumber, String errorMessage, String merchantRefNumber,
                            boolean statusChanged) {
}
