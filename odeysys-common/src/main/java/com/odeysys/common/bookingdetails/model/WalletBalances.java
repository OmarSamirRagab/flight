package com.odeysys.common.bookingdetails.model;

import java.math.BigDecimal;

/** An agency wallet ({@code TT_ORG_FIN_DETAIL}); {@code outstanding} is the used part of the credit limit. */
public record WalletBalances(BigDecimal wallet, BigDecimal topUp, BigDecimal creditBalance, BigDecimal creditLimit,
                             BigDecimal outstanding, BigDecimal outstandingThreshold) {

    public WalletBalances plus(WalletRefund change) {
        return new WalletBalances(wallet.add(change.wallet()), topUp.add(change.topUp()),
                creditBalance.add(change.creditBalance()), creditLimit, outstanding.subtract(change.outstandingPaid()),
                outstandingThreshold);
    }
}
