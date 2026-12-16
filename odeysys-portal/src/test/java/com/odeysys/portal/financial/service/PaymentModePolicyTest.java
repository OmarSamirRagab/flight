package com.odeysys.portal.financial.service;

import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.financial.dto.PaymentMethod;
import com.odeysys.portal.financial.enums.PaymentErrorCode;
import com.odeysys.portal.financial.model.PaymentMode;
import com.odeysys.portal.financial.repository.FinancialRepository;
import com.odeysys.portal.financial.repository.FinancialRepository.FinancialRow;
import com.odeysys.portal.financial.repository.PaymentModeRepository;
import com.odeysys.portal.topup.repository.TopUpBalanceRepository;
import com.odeysys.portal.topup.service.TopUpBalanceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Which payment methods are offered and what they charge, as legacy FinancialServiceImpl. */
class PaymentModePolicyTest {

    private final PaymentModeRepository repository = mock(PaymentModeRepository.class);
    private final FinancialRepository financialRepository = mock(FinancialRepository.class);
    private final PaymentModePolicy policy = new PaymentModePolicy(repository);
    private final FinancialService financial = new FinancialService(financialRepository, policy);

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(policy, "defaultPercent", 2.0);
    }

    @Test
    void chargeIsAgencyThenBranchThenBankThenDefault() {
        agency(mode(14, "BANQUE MISR", "1.5", "4", null));
        branch(mode(14, "BANQUE MISR", "3", "4", null));
        assertThat(policy.chargePercent(user("EGP"), 14, null)).isEqualTo(1.5);

        agency(mode(14, "BANQUE MISR", null, "4", null));
        assertThat(policy.chargePercent(user("EGP"), 14, null)).isEqualTo(3.0);

        branch();
        assertThat(policy.chargePercent(user("EGP"), 14, null)).isEqualTo(4.0);

        agency(mode(14, "BANQUE MISR", null, null, null));
        assertThat(policy.chargePercent(user("EGP"), 14, null)).isEqualTo(2.0);
    }

    @Test
    void zeroIsAChargeAndNotInherited() {
        agency(mode(16, "CREDIT AGRICOLE", "0", "4", null));
        assertThat(policy.chargePercent(user("EGP"), 16, 0.0)).isZero();
    }

    @Test
    void onlyTheBanksTakeACharge() {
        agency(mode(6, "Credit Card", "5", "5", null));
        assertThat(policy.chargePercent(user("EGP"), 6, null)).isZero();
    }

    @Test
    void refusesAPercentThePageDidNotShow() {
        agency(mode(14, "BANQUE MISR", "3", null, null));
        assertThatThrownBy(() -> policy.chargePercent(user("EGP"), 14, 2.0))
                .isInstanceOfSatisfying(ConflictException.class,
                        e -> assertThat(e.getCode()).isEqualTo(PaymentErrorCode.BANK_CHARGE_CHANGED))
                .hasMessage("The bank charge has changed to 3%. Nothing was charged: review the new amount and pay again.");
        assertThatThrownBy(() -> policy.chargePercent(user("EGP"), 14, Double.NaN)).isInstanceOf(ConflictException.class);
        assertThat(policy.chargePercent(user("EGP"), 14, 3.004)).isEqualTo(3.0);
    }

    @Test
    void refusesAModeTheAgencyDoesNotHave() {
        agency();
        assertThatThrownBy(() -> policy.chargePercent(user("EGP"), 14, null)).isInstanceOf(BadRequestException.class)
                .hasMessage("This payment method is not available for your agency.");
    }

    @Test
    void refusesAModeOfTheWrongUseOrCurrency() {
        agency(new PaymentMode(14, "BANQUE MISR", true, 3, 1, null, null, null));
        assertThatThrownBy(() -> policy.requireAllowed(user("EGP"), 14, true)).isInstanceOf(LegacyApiException.class);
        assertThatCode(() -> policy.requireAllowed(user("EGP"), 14, false)).doesNotThrowAnyException();

        agency(mode(16, "CREDIT AGRICOLE", null, null, "EGP"));
        assertThatThrownBy(() -> policy.requireAllowed(user("AED"), 16, true)).isInstanceOf(BadRequestException.class)
                .hasMessage("This payment method does not support your agency's currency (AED).");
        assertThatCode(() -> policy.requireAllowed(user("egp"), 16, true)).doesNotThrowAnyException();
    }

    @Test
    void currencyListEmptyMeansNoneAndNullMeansAll() {
        assertThat(mode(16, "x", null, null, "").supports("EGP")).isFalse();
        assertThat(mode(16, "x", null, null, "EGP,SAR").supports("SAR")).isTrue();
        assertThat(mode(16, "x", null, null, null).supports("AED")).isTrue();
        assertThat(mode(16, "x", null, null, "EGP").supports(null)).isTrue();
    }

    @Test
    void bookingListKeepsBanksWithoutTheGatewayFlagAndDropsUnsupportedCurrencies() {
        agency(mode(2, "Wallet", null, null, null),
                new PaymentMode(14, "BANQUE MISR", false, 3, 3, null, new BigDecimal("2.50"), null),
                mode(16, "Any name", null, null, "EGP"));

        assertThat(financial.paymentMethods(user("AED"), false)).containsExactly(
                new PaymentMethod(2, "Wallet", 0), new PaymentMethod(14, "BANQUE MISR", 2.5));
        assertThat(financial.paymentMethods(user("EGP"), false)).extracting(PaymentMethod::id).containsExactly(2, 14, 16);
    }

    @Test
    void topUpTabsLeaveOutTheWalletAndUnsupportedModes() {
        TopUpBalanceRepository balances = mock(TopUpBalanceRepository.class);
        when(balances.findFinancialRow("AG1")).thenReturn(Optional.of(new TopUpBalanceRepository.FinRow(100, 100, 0, 0,
                0, null, 0, 0, null, null, null, 0, false, 0)));
        when(balances.findAgentCreditLimit(7)).thenReturn(Optional.of("0"));
        when(balances.sumPendingDeposits(anyBoolean(), any())).thenReturn(null);
        agency(mode(1, "Cash", null, null, null), mode(2, "Wallet", null, null, null),
                mode(14, "BANQUE MISR", "3", null, null), mode(16, "CREDIT AGRICOLE", null, null, "EGP"),
                new PaymentMode(17, "Fawry", true, 3, 1, null, null, null));

        var details = new TopUpBalanceService(balances, policy).details(user("AED"));

        assertThat(details.agencyWalletConfig().paymentMethods()).containsExactly(
                new com.odeysys.portal.topup.dto.PaymentMethod(1, 0), new com.odeysys.portal.topup.dto.PaymentMethod(14, 3));
        // A staff share of 0% leaves nothing.
        assertThat(details.walletDetails().availableBalance()).isZero();
    }

    @Test
    void staffShareZeroGivesNothingAndBlankGivesEverything() {
        when(financialRepository.findFinancialRow("AG1")).thenReturn(new FinancialRow(new BigDecimal("500"),
                new BigDecimal("0"), new BigDecimal("0"), new BigDecimal("500"), null, null, null, 0, 0, false, null, null, 0));

        when(financialRepository.findAgentCreditLimit(7)).thenReturn(Optional.of("0"));
        assertThat(financial.financialDetails(user("EGP")).walletBalance()).isZero();

        when(financialRepository.findAgentCreditLimit(7)).thenReturn(Optional.of("40"));
        assertThat(financial.financialDetails(user("EGP")).walletBalance()).isEqualTo(200);

        when(financialRepository.findAgentCreditLimit(7)).thenReturn(Optional.of(""));
        assertThat(financial.financialDetails(user("EGP")).walletBalance()).isEqualTo(500);
    }

    private void agency(PaymentMode... modes) {
        when(repository.findActive("AG1")).thenReturn(List.of(modes));
    }

    private void branch(PaymentMode... modes) {
        when(repository.findActive("BR1")).thenReturn(List.of(modes));
    }

    private static PaymentMode mode(int id, String name, String agency, String bank, String currencies) {
        return new PaymentMode(id, name, true, 3, 3, agency == null ? null : new BigDecimal(agency),
                bank == null ? null : new BigDecimal(bank), currencies);
    }

    private static PortalSessionUser user(String currency) {
        return PortalSessionUser.builder().userId(7).userType(3).agencyCode("AG1").branchCode("BR1")
                .agencyCurrency(currency).products(List.of()).build();
    }
}
