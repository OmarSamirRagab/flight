package com.odeysys.common.transferpnr.service;

import com.odeysys.common.bookingpayment.model.BookingTarget;
import com.odeysys.common.bookingpayment.model.Payer;
import com.odeysys.common.bookingpayment.model.PaymentAmounts;
import com.odeysys.common.bookingpayment.model.PaymentMode;
import com.odeysys.common.bookingpayment.service.BookingTransactionService;
import com.odeysys.common.error.exception.BookingFailedException;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.repository.HeldBookingRepository;
import com.odeysys.common.transferpnr.repository.TransferPnrRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TransferPnrPayStarterTest {

    private static final Payer TARGET_PAYER = new Payer(8, 3, "AGN2", "EGP", 1, 1, 2, "ODY", "s", "n");
    private static final TransferPnrRepository.NewOwner OWNER =
            new TransferPnrRepository.NewOwner("AGN2", "BR2", 8, "agent@agn2.example", "EGP");
    private static final TransferPnrRepository.TransferRequest REQUEST = new TransferPnrRepository.TransferRequest(5,
            "REF", "ABC123", "AGN1", "AGN2", 0, LocalDateTime.of(2026, 12, 1, 10, 0));
    private static final PaymentAmounts AMOUNTS = new PaymentAmounts(BigDecimal.TEN, BigDecimal.ZERO, BigDecimal.ZERO,
            BigDecimal.ZERO, BigDecimal.ZERO);
    private static final FlightOffer OFFER = new FlightOffer("AJet", null, 42, null, List.of(), List.of(), null, null,
            null, false, true, null, new FlightOffer.Pricing(Map.of(), new BigDecimal("15"), new BigDecimal("4"),
            new BigDecimal("2"), new BigDecimal("137"), new BigDecimal("9"), null));

    private TransferPnrRepository repository;
    private HeldBookingRepository heldBookings;
    private BookingTransactionService transactions;
    private TransferPnrPayStarter starter;
    private HeldBookingRepository.Book book;

    @BeforeEach
    void setUp() {
        repository = mock(TransferPnrRepository.class);
        heldBookings = mock(HeldBookingRepository.class);
        transactions = mock(BookingTransactionService.class);
        starter = new TransferPnrPayStarter(repository, heldBookings, transactions);
        book = mock(HeldBookingRepository.Book.class);
        when(book.id()).thenReturn(200L);
        when(book.orderPk()).thenReturn(100L);
        when(book.orderId()).thenReturn("ORD");
        when(book.bookingRef()).thenReturn("REF");
        when(book.searchPccId()).thenReturn(42);
        when(heldBookings.lockOrderAgency(200)).thenReturn(Optional.of("AGN1"));
        when(repository.closePending(5, TransferPnrRepository.ACCEPTED, 8)).thenReturn(1);
        when(repository.moveOwnership(eq(200L), eq(100L), eq(OWNER), any())).thenReturn(1);
        when(heldBookings.updateFares(anyLong(), any(), anyInt(), any())).thenReturn(1);
        when(heldBookings.findSegments(200)).thenReturn(List.of());
    }

    private void start() {
        starter.start(REQUEST, OWNER, TARGET_PAYER, book, OFFER, BigDecimal.ZERO, PaymentMode.WALLET, AMOUNTS,
                BigDecimal.ZERO);
    }

    @Test
    void theRequestIsClaimedTheBookingHandedOverAndTheTargetPays() {
        start();
        InOrder order = inOrder(heldBookings, repository, transactions);
        order.verify(heldBookings).lockOrderAgency(200);
        order.verify(repository).closePending(5, TransferPnrRepository.ACCEPTED, 8);
        order.verify(repository).moveOwnership(eq(200L), eq(100L), eq(OWNER), any());
        ArgumentCaptor<HeldBookingRepository.Fares> fares = ArgumentCaptor.forClass(HeldBookingRepository.Fares.class);
        order.verify(heldBookings).updateFares(eq(200L), fares.capture(), eq(8), any());
        ArgumentCaptor<BookingTarget> target = ArgumentCaptor.forClass(BookingTarget.class);
        order.verify(transactions).start(eq(TARGET_PAYER), target.capture(), eq(PaymentMode.WALLET), eq(AMOUNTS));
        // The sender's agent markup is gone; the target's agency markup is the new one.
        assertThat(fares.getValue().agentMarkup()).isEqualByComparingTo("0");
        assertThat(fares.getValue().agencyMarkup()).isEqualByComparingTo("9");
        assertThat(fares.getValue().odeysysFare()).isEqualByComparingTo("133");
        assertThat(target.getValue().userId()).isEqualTo(8);
        assertThat(target.getValue().openStatus()).isEqualTo(BookingTarget.ON_HOLD);
        assertThat(target.getValue().orderTotal()).isEqualByComparingTo("133");
        assertThat(target.getValue().credentialId()).isEqualTo(42);
        assertThat(target.getValue().firstTravelDate()).isEqualTo(LocalDate.now());
    }

    @Test
    void aRequestClaimedOrEndedMeanwhileStartsNothing() {
        when(repository.closePending(5, TransferPnrRepository.ACCEPTED, 8)).thenReturn(0);
        assertThatThrownBy(this::start).isInstanceOfSatisfying(BookingFailedException.class, e -> {
            assertThat(e.getMessage()).isEqualTo(TransferPnrService.MSG_NOT_YOURS);
            assertThat(e.getData().orderId()).isEqualTo("ORD");
        });
        verify(repository, never()).moveOwnership(anyLong(), anyLong(), any(), any());
        verify(transactions, never()).start(any(), any(), any(), any());
    }

    @Test
    void aBookingPaidOrMovedMeanwhileStartsNothing() {
        when(heldBookings.lockOrderAgency(200)).thenReturn(Optional.of("AGN3"));
        assertThatThrownBy(this::start).isInstanceOf(BookingFailedException.class);
        verify(repository, never()).closePending(anyInt(), anyInt(), anyInt());
        when(heldBookings.lockOrderAgency(200)).thenReturn(Optional.of("AGN1"));
        when(repository.moveOwnership(eq(200L), eq(100L), eq(OWNER), any())).thenReturn(0);
        assertThatThrownBy(this::start).isInstanceOf(BookingFailedException.class);
        verify(transactions, never()).start(any(), any(), any(), any());
    }
}
