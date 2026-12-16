package com.odeysys.common.bookingpayment.model;

/** A payment whose transaction rows exist and that has not been charged yet. */
public record StartedPayment(long transactionPk, String transactionId, PaymentMode mode, PaymentAmounts amounts,
                             BookingTarget booking) {
}
