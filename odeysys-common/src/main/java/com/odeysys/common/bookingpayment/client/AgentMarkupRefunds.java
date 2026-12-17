package com.odeysys.common.bookingpayment.client;

import com.odeysys.common.bookingpayment.model.Payer;

import java.math.BigDecimal;

/**
 * Gives the agent's on-the-fly markup back to the agency after the card paid it (legacy
 * {@code AutoRefundOnFlyMarkupService}): a top-up request finance approves. Implemented by the app that owns top-ups.
 */
public interface AgentMarkupRefunds {

    void refund(Payer payer, String bookingRef, BigDecimal markup);
}
