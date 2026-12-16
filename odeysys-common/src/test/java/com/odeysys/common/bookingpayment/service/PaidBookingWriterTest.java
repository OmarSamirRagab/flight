package com.odeysys.common.bookingpayment.service;

import com.odeysys.common.bookingpayment.model.BookingTarget;
import com.odeysys.common.bookingpayment.model.PaymentAmounts;
import com.odeysys.common.bookingpayment.model.PaymentMode;
import com.odeysys.common.bookingpayment.model.StartedPayment;
import com.odeysys.common.bookingpayment.repository.BookingTransactionRepository;
import com.odeysys.common.bookingpayment.repository.PaidBookingRepository;
import com.odeysys.common.flight.model.TicketOutcome;
import com.odeysys.common.flight.repository.HoldBookingRepository;
import com.odeysys.common.flight.repository.TripHashRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaidBookingWriterTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 4, 10, 0);
    private static final BookingTarget BOOKING = new BookingTarget(100, 200, "ORD", "REF", new BigDecimal("128"),
            LocalDate.of(2027, 1, 10), 7, 0, 42);
    private static final StartedPayment PAYMENT = new StartedPayment(300, "ODY-TR1", PaymentMode.WALLET,
            new PaymentAmounts(BigDecimal.TEN, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO),
            BOOKING);

    private PaidBookingRepository repository;
    private HoldBookingRepository bookings;
    private BookingTransactionRepository transactions;
    private TripHashRepository tripHashes;
    private PaidBookingWriter writer;

    @BeforeEach
    void setUp() {
        repository = mock(PaidBookingRepository.class);
        bookings = mock(HoldBookingRepository.class);
        transactions = mock(BookingTransactionRepository.class);
        tripHashes = mock(TripHashRepository.class);
        when(repository.updateBook(anyLong(), anyInt(), anyInt(), anyInt(), any(), any(), any(), any())).thenReturn(1);
        writer = new PaidBookingWriter(repository, bookings, transactions, tripHashes);
    }

    @Test
    void aTicketedBookingIsBookedWithItsTicketsPaymentAndInvoiceNumber() {
        TicketOutcome.Ticket ticket = new TicketOutcome.Ticket(1, "077-1", "MS");
        writer.record(PAYMENT, TicketOutcome.booked("PNR", "GDS", "tok", List.of(ticket)), "node1", NOW);

        Timestamp now = Timestamp.valueOf(NOW);
        verify(repository).updateBook(200, 0, 2, 1, 1, "node1", "tok", now);
        verify(bookings).updateSegments(200, 2, "PNR", "GDS", now);
        verify(repository).updateSegmentTransaction(200, "ODY-TR1");
        verify(bookings).updatePaxSegments(200, 2);
        verify(bookings).updateNdcResponse(200, "tok");
        verify(repository).updateTicket(200, ticket);
        verify(repository).updateInvoiceBooked(eq(200L), eq("ODY-TR1"), startsWith("INVNDC261204"), eq(42));
        verify(repository).updateOrder(eq(100L), eq(2), eq(false), any(), eq(new BigDecimal("128")));
        verify(transactions).updateBookingStatus(300, 2);
        verify(repository, never()).saveError(anyLong(), any(), any(), any(), any());
        verify(tripHashes, never()).release(any());
    }

    @Test
    void aFailedBookingGetsTheErrorTheQueueAndFreesThePassengers() {
        writer.record(PAYMENT, TicketOutcome.failed("NDC-1", "Fare expired"), "node1", NOW);

        verify(repository).updateBook(eq(200L), eq(0), eq(4), eq(2), eq(null), eq("node1"), eq(null), any());
        verify(repository).saveError(eq(200L), eq("REF"), eq("NDC-1"), eq("Fare expired"), any());
        verify(bookings).insertLogNote(eq(100L), eq(1), eq(4), eq("Booking has been Failed due to Fare expired"),
                any(), any());
        verify(repository).updateOrder(eq(100L), eq(4), eq(true), any(), any());
        verify(transactions).updateBookingStatus(300, 4);
        verify(tripHashes).release("REF");
        verify(repository, never()).updateInvoiceBooked(anyLong(), any(), any(), anyInt());
    }

    @Test
    void anUnknownOutcomeStaysInProgressAndKeepsTheDuplicateGuard() {
        writer.record(PAYMENT, TicketOutcome.unknown("TIMEOUT", "Read timed out"), "node1", NOW);

        verify(repository).updateBook(eq(200L), eq(0), eq(PaidBookingWriter.IN_PROGRESS), eq(2), any(), any(), any(),
                any());
        verify(bookings).insertLogNote(eq(100L), eq(1), eq(1), contains("outcome is unknown"), any(), any());
        verify(tripHashes, never()).release(any());
    }

    @Test
    void aBookingThatLeftItsStatusIsNotOverwritten() {
        when(repository.updateBook(anyLong(), anyInt(), anyInt(), anyInt(), any(), any(), any(), any())).thenReturn(0);
        assertThatThrownBy(() -> writer.record(PAYMENT, TicketOutcome.failed("E", "x"), "node1", NOW))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void onlyABookingAtItsStartStatusIsOpen() {
        when(repository.findBookingStatus(200)).thenReturn(0);
        assertThat(writer.isOpen(BOOKING)).isTrue();
        when(repository.findBookingStatus(200)).thenReturn(2);
        assertThat(writer.isOpen(BOOKING)).isFalse();
        when(repository.findBookingStatus(200)).thenReturn(null);
        assertThat(writer.isOpen(BOOKING)).isFalse();
    }

    @Test
    void aPaymentProblemIsNotedAndQueued() {
        writer.reportPaymentProblem(BOOKING, "no balance", NOW);
        verify(bookings).insertLogNote(eq(100L), eq(1), eq(27), eq("Payment has been Failed due to no balance"),
                any(), any());
        verify(repository).placeInQueue(100);
    }
}
