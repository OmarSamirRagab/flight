package com.odeysys.common.bookingdetails.model;

import java.math.BigDecimal;

/**
 * The cancellation-charge rule of the branch's country ({@code TT_TS_RULES}, type 3).
 *
 * @param leviedBy 1 = one amount for the whole request, else an amount per passenger; null = no charge
 */
public record ChargeRule(Integer leviedBy, BigDecimal adult, BigDecimal child, BigDecimal infant) {

    /** No active rule: nothing is charged, as in legacy. */
    public static final ChargeRule NONE = new ChargeRule(null, null, null, null);
}
