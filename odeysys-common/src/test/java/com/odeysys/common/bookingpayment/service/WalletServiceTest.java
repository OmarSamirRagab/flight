package com.odeysys.common.bookingpayment.service;

import com.odeysys.common.bookingpayment.model.BookingTarget;
import com.odeysys.common.bookingpayment.model.Payer;
import com.odeysys.common.bookingpayment.model.PaymentAmounts;
import com.odeysys.common.bookingpayment.model.PaymentMode;
import com.odeysys.common.bookingpayment.model.StartedPayment;
import com.odeysys.common.bookingpayment.repository.BookingTransactionRepository;
import com.odeysys.common.bookingpayment.repository.WalletRepository;
import com.odeysys.common.bookingpayment.repository.WalletRepository.Change;
import com.odeysys.common.bookingpayment.repository.WalletRepository.Wallet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WalletServiceTest {

    static final Payer PAYER = new Payer(7, 3, "AGN1", "EGP", 1, 1, 2, "ODY", "sess", "node1");
    private static final BookingTarget BOOKING = new BookingTarget(100, 200, "ORD", "REF", new BigDecimal("100"),
            LocalDate.of(2027, 1, 10), 7, 0, 42);

    private WalletRepository wallets;
    private BookingTransactionRepository transactions;
    private WalletService service;

    @BeforeEach
    void setUp() {
        wallets = mock(WalletRepository.class);
        transactions = mock(BookingTransactionRepository.class);
        when(wallets.findAgentShare(7)).thenReturn(Optional.of(""));
        when(wallets.apply(any(), any(), anyInt(), any(), any())).thenReturn(1);
        when(transactions.moveStatus(300, 4, 5)).thenReturn(true);
        service = new WalletService(wallets, transactions);
    }

    private static Wallet wallet(String wallet, String topUp, String credit, boolean creditAgency, boolean blocked) {
        return new Wallet(bd(wallet), bd(topUp), bd(credit), bd("1000"), BigDecimal.ZERO, BigDecimal.ZERO,
                creditAgency, blocked, 15, null, 0);
    }

    private static StartedPayment payment(String pay, String adjustment) {
        return new StartedPayment(300, "ODY-TR1", PaymentMode.WALLET, new PaymentAmounts(bd(pay), BigDecimal.ZERO,
                BigDecimal.ZERO, bd(adjustment), BigDecimal.ZERO), BOOKING);
    }

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    private void stored(Wallet wallet) {
        when(wallets.find("AGN1")).thenReturn(Optional.of(wallet));
        when(wallets.lock("AGN1")).thenReturn(Optional.of(wallet));
    }

    private Change debited() {
        ArgumentCaptor<Change> change = ArgumentCaptor.forClass(Change.class);
        verify(wallets).apply(eq("AGN1"), change.capture(), eq(7), eq("ODY-TR1"), any());
        return change.getValue();
    }

    @Test
    void theBalanceMustCoverTheAmount() {
        stored(wallet("100", "100", "0", false, false));
        assertThat(service.canPay(PAYER, bd("100"))).isTrue();
        assertThat(service.canPay(PAYER, bd("100.01"))).isFalse();
    }

    @Test
    void anAgencyWithoutCreditPaysOnlyFromItsTopUpBalance() {
        stored(wallet("500", "50", "450", false, false));
        assertThat(service.canPay(PAYER, bd("100"))).isFalse();
        stored(wallet("500", "50", "450", true, false));
        assertThat(service.canPay(PAYER, bd("100"))).isTrue();
    }

    @Test
    void aBlockedWalletCannotPayAndExpiredCreditTermsBlockIt() {
        stored(wallet("500", "500", "0", true, true));
        assertThat(service.canPay(PAYER, bd("100"))).isFalse();

        stored(new Wallet(bd("500"), bd("500"), bd("0"), bd("1000"), bd("10"), BigDecimal.ZERO, true, false, 15,
                LocalDateTime.now().minusDays(1), 5));
        assertThat(service.canPay(PAYER, bd("100"))).isFalse();
        verify(wallets).block("AGN1");
    }

    @Test
    void anAgentSpendsOnlyTheirShareAndZeroMeansNothing() {
        stored(wallet("1000", "1000", "0", true, false));
        when(wallets.findAgentShare(7)).thenReturn(Optional.of("10"));
        assertThat(service.canPay(PAYER, bd("100"))).isTrue();
        assertThat(service.canPay(PAYER, bd("101"))).isFalse();
        when(wallets.findAgentShare(7)).thenReturn(Optional.of("0"));
        assertThat(service.canPay(PAYER, bd("1"))).isFalse();
    }

    @Test
    void reversedTopUpsAreNotAvailable() {
        stored(new Wallet(bd("100"), bd("100"), bd("0"), bd("0"), bd("0"), bd("30"), false, false, null, null, 0));
        assertThat(service.canPay(PAYER, bd("71"))).isFalse();
        assertThat(service.canPay(PAYER, bd("70"))).isTrue();
    }

    @Test
    void anAgencyWithoutAWalletCannotPay() {
        when(wallets.find("AGN1")).thenReturn(Optional.empty());
        assertThat(service.canPay(PAYER, bd("1"))).isFalse();
    }

    @Test
    void aPaymentFromTheTopUpBalanceKeepsTheLegacyRoundUpQuirk() {
        stored(wallet("500", "500", "0", true, false));
        service.debit(PAYER, payment("100.30", "0.70"));
        Change change = debited();
        assertThat(change.wallet()).isEqualByComparingTo("-99.60");
        assertThat(change.topUp()).isEqualByComparingTo("-99.60");
        assertThat(change.outstanding()).isZero();
        assertThat(change.creditTermsDate()).isEqualTo(LocalDate.now().plusDays(15).atStartOfDay());
        verify(transactions).updateWalletMode(300, 0);
        verify(wallets).insertBookingAudit(eq("AGN1"), eq(1), eq(2), any(), eq("EGP"), any(), eq("ODY-TR1"), eq(3),
                eq(7), any());
    }

    @Test
    void aCreditPaymentUsesTheRemainingTopUpFirst() {
        stored(wallet("1050", "50", "1000", true, false));
        service.debit(PAYER, payment("100", "0"));
        Change change = debited();
        assertThat(change.wallet()).isEqualByComparingTo("-100");
        assertThat(change.topUp()).isEqualByComparingTo("-50");
        assertThat(change.outstanding()).isEqualByComparingTo("50");
        assertThat(change.creditBalance()).isEqualByComparingTo("-50");
        verify(transactions).updateWalletMode(300, 1);
    }

    @Test
    void aCreditPaymentWithoutTopUpGoesWhollyOnCredit() {
        stored(wallet("1000", "0", "1000", true, false));
        service.debit(PAYER, payment("100.30", "0.70"));
        Change change = debited();
        assertThat(change.wallet()).isEqualByComparingTo("-101");
        assertThat(change.outstanding()).isEqualByComparingTo("101");
        assertThat(change.creditBalance()).isEqualByComparingTo("-101");
        assertThat(change.topUp()).isZero();
    }

    @Test
    void nothingIsDebitedWhenTheBalanceIsGoneOrThePaymentWasAlreadyHandled() {
        stored(wallet("50", "50", "0", true, false));
        assertThatThrownBy(() -> service.debit(PAYER, payment("100", "0")))
                .isInstanceOf(WalletService.DebitRefusedException.class);

        stored(wallet("500", "500", "0", true, false));
        when(transactions.moveStatus(300, 4, 5)).thenReturn(false);
        assertThatThrownBy(() -> service.debit(PAYER, payment("100", "0")))
                .isInstanceOf(WalletService.DebitRefusedException.class);
        verify(wallets, never()).apply(any(), any(), anyInt(), any(), any());
    }

    @Test
    void aWalletBlockedMeanwhileIsNotChargedOnCredit() {
        stored(wallet("1000", "0", "1000", true, true));
        assertThatThrownBy(() -> service.debit(PAYER, payment("100", "0")))
                .isInstanceOf(WalletService.DebitRefusedException.class);
        verify(wallets, never()).apply(any(), any(), anyInt(), any(), any());
    }
}
