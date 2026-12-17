package com.odeysys.common.bookingdetails.model;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Every branch of legacy {@code updateAgentWalletTransactional}, worked out by hand. */
class WalletRefundTest {

    @ParameterizedTest(name = "outstanding {0}, top-up {1}, refund {2}")
    @CsvSource({
            // outstanding, topUp, refund | topUp, outstandingPaid, unblocks, settled, settledToTopUp
            "0,    300, 900,  900,  0,    true,  0,    900",
            "1000, 0,   900,  0,    900,  true,  900,  0",
            "2000, 0,   900,  0,    900,  false, 900,  0",
            "1000, 300, 900,  -100, 1000, true,  1100, 0",
            "2000, 300, 900,  -300, 1200, false, 900,  0",
            "1200, 300, 900,  -300, 1200, true,  900,  0",
            "500,  300, 900,  400,  500,  true,  500,  400",
            "900,  300, 900,  0,    900,  true,  900,  0"})
    void refund(BigDecimal outstanding, BigDecimal topUp, BigDecimal refund, BigDecimal topUpChange, BigDecimal paid,
                boolean unblocks, BigDecimal settled, BigDecimal settledToTopUp) {
        BigDecimal limit = new BigDecimal("6000");
        WalletBalances before = new WalletBalances(limit.subtract(outstanding).add(topUp), topUp,
                limit.subtract(outstanding), limit, outstanding, new BigDecimal("100"));

        WalletRefund change = WalletRefund.of(before, refund);

        assertThat(List.of(change.wallet(), change.topUp(), change.creditBalance(), change.outstandingPaid(),
                change.settled(), change.settledToTopUp())).usingElementComparator(BigDecimal::compareTo)
                .containsExactly(refund, topUpChange, paid, paid, settled, settledToTopUp);
        assertThat(change.unblocks()).isEqualTo(unblocks);
        WalletBalances after = before.plus(change);
        assertThat(after.wallet()).isEqualByComparingTo(after.topUp().add(after.creditBalance()));
    }
}
