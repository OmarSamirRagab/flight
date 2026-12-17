package com.odeysys.admin.topup;

import com.odeysys.admin.topup.model.TopUpCredit;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class TopUpCreditTest {

    /** The cases of legacy {@code updateWalletByApproveTopUP}. */
    @ParameterizedTest(name = "top-up {0}, owes {1}, balance {2}")
    @CsvSource({
            "100,   0,  0,   0,  100",
            "100,   0, 30,   0,  100",
            "100,  40, 30,  40,   60",
            "100, 100, 30, 100,    0",
            "100, 250,  0, 100,    0",
            "100, 250, 30, 130,  -30",
            "100, 120, 30, 120,  -20",
            "100, 130, 30, 130,  -30",
            "100, 250, -5, 100,    0",
            "0.005, 0.003, 0, 0.003, 0.002"})
    void paysTheOutstandingCreditFirst(BigDecimal amount, BigDecimal outstanding, BigDecimal balance, BigDecimal settled,
                                       BigDecimal topUp) {
        TopUpCredit credit = TopUpCredit.of(amount, outstanding, balance);
        assertThat(credit.settled()).isEqualByComparingTo(settled);
        assertThat(credit.topUp()).isEqualByComparingTo(topUp);
        assertThat(credit.settled().add(credit.topUp())).as("the wallet grows by the amount").isEqualByComparingTo(amount);
    }
}
