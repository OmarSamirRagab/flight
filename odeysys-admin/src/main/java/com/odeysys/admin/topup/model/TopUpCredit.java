package com.odeysys.admin.topup.model;

import java.math.BigDecimal;

/**
 * What an approved top-up does to the wallet: it first pays the outstanding credit, together with the top-up balance
 * that is still there, and the rest is added to the top-up balance. The wallet always grows by the full amount.
 *
 * @param amount  of the top-up
 * @param settled part of the outstanding credit that is paid; the credit limit balance grows by it
 * @param topUp   change of the top-up balance; negative when that balance helps to pay
 */
public record TopUpCredit(BigDecimal amount, BigDecimal settled, BigDecimal topUp) {

    public static TopUpCredit of(BigDecimal amount, BigDecimal outstanding, BigDecimal topUpBalance) {
        BigDecimal settled = outstanding.max(BigDecimal.ZERO).min(amount.add(topUpBalance.max(BigDecimal.ZERO)));
        return new TopUpCredit(amount, settled, amount.subtract(settled));
    }
}
