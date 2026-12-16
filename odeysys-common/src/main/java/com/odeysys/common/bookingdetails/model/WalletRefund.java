package com.odeysys.common.bookingdetails.model;

import java.math.BigDecimal;

/**
 * How a refund changes an agency wallet: port of legacy {@code OrganizationService.updateAgentWalletTransactional}. It
 * pays the outstanding credit first (with the top-up balance, when there is any), the rest goes to the top-up balance.
 *
 * @param outstandingPaid taken off the outstanding credit
 * @param unblocks        the outstanding credit is back within the agency's threshold
 * @param settled         {@code SETTLEMENT_AMOUNT}
 * @param settledToTopUp  {@code TOPUP_AMOUNT} of the settlement
 */
public record WalletRefund(BigDecimal wallet, BigDecimal topUp, BigDecimal creditBalance, BigDecimal outstandingPaid,
                           boolean unblocks, BigDecimal settled, BigDecimal settledToTopUp) {

    public static WalletRefund of(WalletBalances balances, BigDecimal refund) {
        BigDecimal outstanding = balances.outstanding();
        BigDecimal paid;
        BigDecimal topUpChange;
        BigDecimal settled;
        BigDecimal settledToTopUp = BigDecimal.ZERO;
        if (outstanding.signum() <= 0) {
            paid = BigDecimal.ZERO;
            topUpChange = refund;
            settled = BigDecimal.ZERO;
            settledToTopUp = refund;
        } else if (outstanding.compareTo(refund) > 0) {
            BigDecimal fromTopUp = balances.topUp().max(BigDecimal.ZERO).min(outstanding.subtract(refund));
            paid = refund.add(fromTopUp);
            topUpChange = fromTopUp.negate();
            // Legacy adds what is left of the top-up balance here.
            settled = refund.add(balances.topUp().max(BigDecimal.ZERO).subtract(fromTopUp));
        } else {
            paid = outstanding;
            topUpChange = refund.subtract(outstanding);
            settled = outstanding;
            settledToTopUp = topUpChange;
        }
        boolean unblocks = outstanding.subtract(paid).max(BigDecimal.ZERO)
                .compareTo(balances.outstandingThreshold()) <= 0;
        return new WalletRefund(paid.add(topUpChange), topUpChange, paid, paid, unblocks, settled, settledToTopUp);
    }
}
