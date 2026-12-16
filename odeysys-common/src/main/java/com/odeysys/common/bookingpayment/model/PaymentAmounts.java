package com.odeysys.common.bookingpayment.model;

import java.math.BigDecimal;

/**
 * What one booking payment charges, agency currency (legacy {@code PaymentRequest} amounts).
 *
 * @param payAmount        {@code payAmount} / {@code TT_TS_TRANSACTION.BOOKING_AMOUNT}: the booking without bank charge
 * @param surcharge        bank charge amount, 0 for the wallet
 * @param surchargePercent the bank charge % it was worked out with
 * @param adjustment       round-up to a whole amount, 0 when the agency does not round up
 * @param gatewayAmount    {@code pgPaymentAmount}: what the bank is asked to charge, 0 for the wallet
 */
public record PaymentAmounts(BigDecimal payAmount, BigDecimal surcharge, BigDecimal surchargePercent,
                             BigDecimal adjustment, BigDecimal gatewayAmount) {

    /** Legacy {@code TT_TS_TRANSACTION.TOTAL_AMOUNT}. */
    public BigDecimal total() {
        return payAmount.add(surcharge).add(adjustment);
    }

    /** The amount the wallet balance must cover (the bank charge never applies to the wallet). */
    public BigDecimal walletAmount() {
        return payAmount.add(adjustment);
    }
}
