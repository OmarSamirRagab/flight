package com.odeysys.common.bookingdetails.model;

import java.math.BigDecimal;
import java.util.List;

/**
 * The amounts of a void or refund request, in the booking currency.
 *
 * @param booking  what was paid for the passengers
 * @param discount the rule-engine discount they had
 * @param penalty  what the supplier keeps
 * @param charge   the platform's cancellation or void charge
 * @param refund   credited to the wallet (never negative)
 * @param gross    the refund before the charge, as the refund record shows it
 * @param shares   one per passenger, in request order
 */
public record RefundAmounts(BigDecimal booking, BigDecimal discount, BigDecimal penalty, BigDecimal charge,
                            BigDecimal refund, BigDecimal gross, List<Share> shares) {

    public record Share(int passengerNo, int passengerType, BigDecimal booking, BigDecimal discount,
                        BigDecimal penalty, BigDecimal charge, BigDecimal refund) {}
}
