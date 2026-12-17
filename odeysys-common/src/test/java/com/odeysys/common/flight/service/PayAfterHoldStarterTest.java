package com.odeysys.common.flight.service;

import com.odeysys.common.bookingpayment.model.BookingTarget;
import com.odeysys.common.bookingpayment.model.Payer;
import com.odeysys.common.bookingpayment.model.PaymentAmounts;
import com.odeysys.common.bookingpayment.model.PaymentMode;
import com.odeysys.common.bookingpayment.service.BookingTransactionService;
import com.odeysys.common.error.exception.BookingFailedException;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.repository.HeldBookingRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PayAfterHoldStarterTest {

    private static final Payer PAYER = new Payer(7, 3, "AGN1", "EGP", 1, 1, 2, "ODY", "sess", "node1");
    private static final PaymentAmounts AMOUNTS = new PaymentAmounts(BigDecimal.TEN, BigDecimal.ZERO, BigDecimal.ZERO,
            BigDecimal.ZERO, BigDecimal.ZERO);

    private HeldBookingRepository repository;
    private BookingTransactionService transactions;
    private PayAfterHoldStarter starter;

    @BeforeEach
    void setUp() {
        repository = mock(HeldBookingRepository.class);
        when(repository.findSegments(200)).thenReturn(PayAfterHoldServiceTest.segments());
        when(repository.updateFares(anyLong(), any(), anyInt(), any())).thenReturn(1);
        when(repository.lockOrderAgency(200)).thenReturn(Optional.of("AGN1"));
        transactions = mock(BookingTransactionService.class);
        starter = new PayAfterHoldStarter(repository, transactions);
    }

    private static FlightOffer offer(String selling, String agencyMarkup) {
        return new FlightOffer("AJet", null, 42, null, List.of(), List.of(), null, null, null, false, true, null,
                new FlightOffer.Pricing(Map.of(), new BigDecimal("15"), new BigDecimal("4"), new BigDecimal("2"),
                        new BigDecimal(selling), new BigDecimal(agencyMarkup), null));
    }

    @Test
    void aNewPriceIsWrittenOnTheHoldBeforeThePaymentStarts() {
        starter.start(PAYER, PayAfterHoldServiceTest.book(3, null, "AJet"), offer("137", "7"), new BigDecimal("5"),
                PaymentMode.WALLET, AMOUNTS, BigDecimal.ZERO);

        ArgumentCaptor<HeldBookingRepository.Fares> fares = ArgumentCaptor.forClass(HeldBookingRepository.Fares.class);
        verify(repository).updateFares(eq(200L), fares.capture(), eq(7), any());
        assertThat(fares.getValue().odeysysFare()).isEqualByComparingTo("133");
        assertThat(fares.getValue().invoiceAmount()).isEqualByComparingTo("145");
        ArgumentCaptor<BookingTarget> target = ArgumentCaptor.forClass(BookingTarget.class);
        verify(transactions).start(eq(PAYER), target.capture(), eq(PaymentMode.WALLET), eq(AMOUNTS));
        assertThat(target.getValue()).isEqualTo(new BookingTarget(100, 200, "ORD", "REF", new BigDecimal("133"),
                LocalDate.of(2027, 1, 10), 7, 3, 42));
    }

    @Test
    void anUnchangedPriceIsNotWritten() {
        starter.start(PAYER, PayAfterHoldServiceTest.book(3, null, "AJet"), offer("132", "7"), new BigDecimal("5"),
                PaymentMode.WALLET, AMOUNTS, BigDecimal.ZERO);
        verify(repository, never()).updateFares(anyLong(), any(), anyInt(), any());
    }

    @Test
    void aHoldThatLeftItsStatusIsNotRepriced() {
        when(repository.updateFares(anyLong(), any(), anyInt(), any())).thenReturn(0);
        assertThatThrownBy(() -> starter.start(PAYER, PayAfterHoldServiceTest.book(3, null, "AJet"),
                offer("137", "7"), BigDecimal.ZERO, PaymentMode.WALLET, AMOUNTS, BigDecimal.ZERO))
                .isInstanceOf(BookingFailedException.class);
        verify(transactions, never()).start(any(), any(), any(), any());
    }

    @Test
    void theSavedExtrasStayInTheAmountsOfARepricedHold() {
        starter.start(PAYER, PayAfterHoldServiceTest.book(3, null, "AJet"), offer("137", "7"), new BigDecimal("5"),
                PaymentMode.WALLET, AMOUNTS, new BigDecimal("30.50"));
        ArgumentCaptor<HeldBookingRepository.Fares> fares = ArgumentCaptor.forClass(HeldBookingRepository.Fares.class);
        verify(repository).updateFares(eq(200L), fares.capture(), eq(7), any());
        assertThat(fares.getValue().odeysysFare()).isEqualByComparingTo("133");
        assertThat(fares.getValue().agentAmount()).isEqualByComparingTo("163.50");
        assertThat(fares.getValue().invoiceAmount()).isEqualByComparingTo("175.50");
        ArgumentCaptor<BookingTarget> target = ArgumentCaptor.forClass(BookingTarget.class);
        verify(transactions).start(any(), target.capture(), any(), any());
        assertThat(target.getValue().orderTotal()).isEqualByComparingTo("163.50");
    }

    @Test
    void aHoldTransferredMeanwhileIsNotPaidByItsFormerAgency() {
        when(repository.lockOrderAgency(200)).thenReturn(Optional.of("AGN2"));
        assertThatThrownBy(() -> starter.start(PAYER, PayAfterHoldServiceTest.book(3, null, "AJet"),
                offer("137", "7"), BigDecimal.ZERO, PaymentMode.WALLET, AMOUNTS, BigDecimal.ZERO))
                .isInstanceOf(BookingFailedException.class).hasMessage(PayAfterHoldStarter.MSG_TRANSFERRED);
        verify(repository, never()).cancelPendingTransfers(any(), anyInt(), any());
        verify(transactions, never()).start(any(), any(), any(), any());
    }

    @Test
    void theOwnerPayingEndsAPendingTransferFirst() {
        starter.start(PAYER, PayAfterHoldServiceTest.book(3, null, "AJet"), offer("132", "7"), new BigDecimal("5"),
                PaymentMode.WALLET, AMOUNTS, BigDecimal.ZERO);
        org.mockito.InOrder order = org.mockito.Mockito.inOrder(repository, transactions);
        order.verify(repository).lockOrderAgency(200);
        order.verify(repository).cancelPendingTransfers(eq("REF"), eq(7), any());
        order.verify(transactions).start(any(), any(), any(), any());
    }
}
