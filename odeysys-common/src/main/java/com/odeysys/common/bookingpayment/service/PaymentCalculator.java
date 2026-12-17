package com.odeysys.common.bookingpayment.service;

import com.odeysys.common.bookingpayment.model.PaymentAmounts;
import com.odeysys.common.bookingpayment.model.PaymentMode;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * The amounts of a booking payment: port of legacy {@code BookingMapperImpl.setSurchargeAmount},
 * {@code ProcessMakePaymentHelper.calculateTransactionAmount} and {@code processFlightRequest} for a flight without
 * UCCF or branch markup. Exact decimals instead of doubles, so a double's error never adds a cent to a ceiling.
 */
public final class PaymentCalculator {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final int PORTAL = 1;

    private PaymentCalculator() {
    }

    /**
     * @param sellingPrice     legacy {@code odeysysPrice}, before discount and without agency / agent markup, plus the
     *                         price of the extras
     * @param agentMarkup      the agent's on-the-fly markup; only Banque Misr in the portal charges it to the card
     * @param surchargePercent the bank charge % worked out on the server, 0 for the wallet
     */
    public static PaymentAmounts amounts(PaymentMode mode, BigDecimal sellingPrice, BigDecimal discount,
                                         BigDecimal agentMarkup, BigDecimal surchargePercent, int bookingFrom,
                                         int roundUpStatus, int decimals) {
        BigDecimal net = sellingPrice.subtract(discount);
        BigDecimal surcharge = net.multiply(surchargePercent).divide(HUNDRED).setScale(2, RoundingMode.HALF_UP);
        BigDecimal pay = ceiling(net, decimals);
        boolean roundUp = roundUpStatus == 0;
        if (!mode.isBank()) {
            return new PaymentAmounts(pay, surcharge, surchargePercent, roundUp ? toWhole(pay) : BigDecimal.ZERO,
                    BigDecimal.ZERO);
        }
        BigDecimal card = ceiling(chargesAgentMarkup(mode, bookingFrom, agentMarkup) ? net.add(agentMarkup) : net,
                decimals);
        BigDecimal adjustment = roundUp ? toWhole(card) : BigDecimal.ZERO;
        BigDecimal gateway = card.add(surcharge);
        if (mode == PaymentMode.CREDIT_AGRICOLE) {
            // Legacy added the round-up to the card for this bank only; Banque Misr records it but does not charge it.
            gateway = gateway.add(adjustment).setScale(Math.max(decimals, 2), RoundingMode.HALF_UP);
        }
        return new PaymentAmounts(pay, surcharge, surchargePercent, adjustment, gateway);
    }

    /** Legacy "For Portal only": the card pays the agent's markup too, which is then refunded to the agency wallet. */
    public static boolean chargesAgentMarkup(PaymentMode mode, int bookingFrom, BigDecimal agentMarkup) {
        return mode == PaymentMode.BANQUE_MISR && bookingFrom == PORTAL && agentMarkup.signum() > 0;
    }

    private static BigDecimal ceiling(BigDecimal amount, int decimals) {
        return amount.setScale(decimals, RoundingMode.CEILING);
    }

    private static BigDecimal toWhole(BigDecimal amount) {
        return amount.setScale(0, RoundingMode.CEILING).subtract(amount);
    }
}
