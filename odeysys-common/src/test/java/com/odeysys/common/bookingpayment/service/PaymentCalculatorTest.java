package com.odeysys.common.bookingpayment.service;

import com.odeysys.common.bookingpayment.model.PaymentAmounts;
import com.odeysys.common.bookingpayment.model.PaymentMode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentCalculatorTest {

    private static PaymentAmounts of(PaymentMode mode, String price, String discount, String markup, String percent,
                                     int roundUp, int decimals) {
        return PaymentCalculator.amounts(mode, new BigDecimal(price), new BigDecimal(discount), new BigDecimal(markup),
                new BigDecimal(percent), 1, roundUp, decimals);
    }

    @Test
    void theWalletPaysThePriceLessDiscountRoundedUpAtTheCurrencyDecimals() {
        PaymentAmounts a = of(PaymentMode.WALLET, "104.301", "4", "50", "0", 1, 2);
        assertThat(a.payAmount()).isEqualByComparingTo("100.31");
        assertThat(a.adjustment()).isZero();
        assertThat(a.gatewayAmount()).isZero();
        assertThat(a.total()).isEqualByComparingTo("100.31");
    }

    @Test
    void anAgencyThatRoundsUpGetsTheAdjustmentToTheWholeAmount() {
        PaymentAmounts a = of(PaymentMode.WALLET, "100.30", "0", "0", "0", 0, 2);
        assertThat(a.adjustment()).isEqualByComparingTo("0.70");
        assertThat(a.walletAmount()).isEqualByComparingTo("101");
    }

    @Test
    void banqueMisrChargesTheAgentMarkupAndTheBankChargeButNotTheRoundUp() {
        PaymentAmounts a = of(PaymentMode.BANQUE_MISR, "100.30", "0", "10", "2", 0, 2);
        assertThat(a.surcharge()).isEqualByComparingTo("2.01");
        assertThat(a.gatewayAmount()).isEqualByComparingTo("112.31");
        assertThat(a.adjustment()).isEqualByComparingTo("0.70");
        assertThat(a.payAmount()).isEqualByComparingTo("100.30");
        assertThat(a.total()).isEqualByComparingTo("103.01");
    }

    @Test
    void creditAgricoleChargesTheRecordedTotalWithoutTheAgentMarkup() {
        PaymentAmounts a = of(PaymentMode.CREDIT_AGRICOLE, "100.30", "0", "10", "2", 0, 2);
        assertThat(a.gatewayAmount()).isEqualByComparingTo("103.01").isEqualByComparingTo(a.total());
    }

    @Test
    void anExactAmountIsNotPushedUpByACent() {
        // Legacy doubles: 100.10 * 100 = 10010.000000000002, ceiling 100.11.
        assertThat(of(PaymentMode.WALLET, "100.10", "0", "0", "0", 1, 2).payAmount()).isEqualByComparingTo("100.10");
    }
}
