package com.odeysys.portal.topup.model;

/** What a started top-up created. */
public record TopUp(long orderPk, String orderId, long topUpId, String tpRefNo, long transactionPk,
                    String transactionId, double amount, double surcharge, String currency) {
    public double total() {
        return amount + surcharge;
    }
}
