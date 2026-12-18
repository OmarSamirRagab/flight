package com.odeysys.common.topup.model;

/**
 * A Fawry payment request with its Fawry reference.
 *
 * @param merchantReference our reference at Fawry ({@code ONLINE_PAYMENT_DETAILS.UUID})
 * @param status            {@code PAYMENT_PENDING} or {@code PAID}
 * @param reference         the number the customer pays with
 */
public record FawryPayment(long id, String merchantReference, int userId, String organization, String transactionId,
                           String tpRefNo, double amount, String status, String reference) {
}
