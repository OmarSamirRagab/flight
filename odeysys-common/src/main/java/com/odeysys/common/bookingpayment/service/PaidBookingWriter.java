package com.odeysys.common.bookingpayment.service;

import com.odeysys.common.bookingpayment.model.BookingTarget;
import com.odeysys.common.bookingpayment.model.StartedPayment;
import com.odeysys.common.bookingpayment.repository.BookingTransactionRepository;
import com.odeysys.common.bookingpayment.repository.PaidBookingRepository;
import com.odeysys.common.flight.model.TicketOutcome;
import com.odeysys.common.flight.repository.HoldBookingRepository;
import com.odeysys.common.flight.repository.TripHashRepository;
import com.odeysys.common.flight.service.BookingIds;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * Records what a paid booking became, each step in one transaction: port of legacy {@code updateForProducts}
 * ({@code updateBookingRecord}, {@code processDBDetailsFlight}, {@code updateAgentModalStatus}),
 * {@code updateTransactionStatus}, {@code addToQueue} and {@code clearTripHashIfApplicable}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaidBookingWriter {

    /** Legacy "booking in progress": the supplier's answer was not received. Keeps the duplicate guard. */
    public static final int IN_PROGRESS = 1;
    public static final int BOOKED = 2;
    public static final int BOOKING_FAILED = 4;

    private static final int TRANSACTION_SUCCESS = 1;
    private static final int TRANSACTION_FAILED = 2;
    private static final int SUPPLIER_PAID_CASH = 1;
    /** Legacy queue "payment failure". */
    private static final int QUEUE_PAYMENT_FAILED = 27;
    private static final String INVOICE_PREFIX = "INVNDC";
    private static final int RESPONSE_ORDER_ID_MAX = 500;
    private static final DateTimeFormatter GMT = DateTimeFormatter.ofPattern("d MMM yyyy HH:mm:ss 'GMT'", Locale.ENGLISH);

    private final PaidBookingRepository repository;
    private final HoldBookingRepository bookings;
    private final BookingTransactionRepository transactions;
    private final TripHashRepository tripHashes;

    /** Whether the booking still has the status it was started with, so it may be sent to the supplier. */
    public boolean isOpen(BookingTarget booking) {
        Integer status = repository.findBookingStatus(booking.flightBookId());
        return status != null && status == booking.openStatus();
    }

    /**
     * Writes the supplier's outcome; if that fails, at least the status and a note (the ticket may exist, so it must
     * never be lost silently).
     */
    @Transactional
    public void record(StartedPayment payment, TicketOutcome outcome, String instanceId, LocalDateTime nowTime) {
        BookingTarget booking = payment.booking();
        Timestamp now = Timestamp.valueOf(nowTime);
        int status = status(outcome);
        boolean booked = outcome.booked();
        String token = outcome.bookingToken() == null || outcome.bookingToken().isBlank()
                || outcome.bookingToken().length() > RESPONSE_ORDER_ID_MAX ? null : outcome.bookingToken();
        if (repository.updateBook(booking.flightBookId(), booking.openStatus(), status,
                booked ? TRANSACTION_SUCCESS : TRANSACTION_FAILED, booked ? SUPPLIER_PAID_CASH : null, instanceId,
                token, now) != 1) {
            throw new IllegalStateException("Booking " + booking.bookingRef() + " is no longer at status "
                    + booking.openStatus());
        }
        bookings.updateSegments(booking.flightBookId(), status, outcome.pnr(), outcome.gdsPnr(), now);
        repository.updateSegmentTransaction(booking.flightBookId(), payment.transactionId());
        bookings.updatePaxSegments(booking.flightBookId(), status);
        if (booked) {
            if (outcome.bookingToken() != null) {
                bookings.updateNdcResponse(booking.flightBookId(), outcome.bookingToken());
            }
            outcome.tickets().forEach(ticket -> repository.updateTicket(booking.flightBookId(), ticket));
            repository.updateInvoiceBooked(booking.flightBookId(), payment.transactionId(),
                    INVOICE_PREFIX + BookingIds.randomSuffix(nowTime.toLocalDate()), booking.credentialId());
        } else {
            repository.saveError(booking.flightBookId(), booking.bookingRef(),
                    truncate(outcome.errorCode() == null ? "ERR" : outcome.errorCode(), 50),
                    truncate(outcome.message(), 500), now);
            note(booking, status, failureNote(outcome), nowTime);
        }
        repository.updateOrder(booking.orderPk(), status, !booked, Timestamp.valueOf(BookingIds.paymentDueDate(
                booking.firstTravelDate(), nowTime).atStartOfDay()), booking.orderTotal());
        bookings.updateProductRef(booking.orderPk(), booking.bookingRef(), status,
                bookings.findInvoiceTransactionId(booking.flightBookId()).orElse(null), booking.userId(), now);
        repository.saveQueueHistory(booking.orderPk(), booking.bookingRef(), status, booking.userId(), now);
        transactions.updateBookingStatus(payment.transactionPk(), status);
        if (status == BOOKING_FAILED) {
            tripHashes.release(booking.bookingRef());
        }
    }

    /** Last resort when {@link #record} failed: the status, the PNR in an error row and the queue, on their own. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordStatusOnly(StartedPayment payment, TicketOutcome outcome, LocalDateTime nowTime) {
        BookingTarget booking = payment.booking();
        Timestamp now = Timestamp.valueOf(nowTime);
        repository.updateBookStatusOnly(booking.flightBookId(), booking.openStatus(), status(outcome), now);
        String message = outcome.booked() ? "Booked with PNR " + outcome.gdsPnr() + " " + outcome.pnr()
                + " but not fully recorded" : outcome.message();
        repository.saveError(booking.flightBookId(), booking.bookingRef(), outcome.booked() ? "ERR"
                : truncate(outcome.errorCode() == null ? "ERR" : outcome.errorCode(), 50), truncate(message, 500), now);
        repository.placeInQueue(booking.orderPk());
        if (status(outcome) == BOOKING_FAILED) {
            tripHashes.release(booking.bookingRef());
        }
    }

    /** Legacy {@code addToQueue}: a note about the money and the order placed in the staff queue. */
    @Transactional
    public void reportPaymentProblem(BookingTarget booking, String reason, LocalDateTime now) {
        note(booking, QUEUE_PAYMENT_FAILED, "Payment has been Failed due to " + reason, now);
        repository.placeInQueue(booking.orderPk());
    }

    /**
     * While the customer is on the bank's page the passengers are not blocked (legacy released the hashes of a booking
     * still at status 0), so an abandoned payment can be started again.
     */
    public void releaseTripHashes(BookingTarget booking) {
        tripHashes.release(booking.bookingRef());
    }

    /** Takes the hashes back before the supplier is called; throws {@code DuplicateKeyException} when booked meanwhile. */
    @Transactional
    public void reserveTripHashes(BookingTarget booking, List<String> hashes) {
        for (int i = 0; i < hashes.size(); i++) {
            repository.reserveTripHash(booking.bookingRef(), i + 1, hashes.get(i));
        }
    }

    private static int status(TicketOutcome outcome) {
        return switch (outcome.status()) {
            case BOOKED -> BOOKED;
            case FAILED -> BOOKING_FAILED;
            case UNKNOWN -> IN_PROGRESS;
        };
    }

    private static String failureNote(TicketOutcome outcome) {
        if (outcome.status() == TicketOutcome.Status.UNKNOWN) {
            return "Booking outcome is unknown, check the airline for a ticket before booking again: "
                    + outcome.message();
        }
        return outcome.message() == null ? "Booking has been failed."
                : "Booking has been Failed due to " + outcome.message();
    }

    private void note(BookingTarget booking, int operationType, String text, LocalDateTime now) {
        bookings.insertLogNote(booking.orderPk(), bookings.findLastLogSeq(booking.orderPk()) + 1, operationType,
                truncate(text, 500), GMT.format(now.atZone(ZoneId.systemDefault())
                        .withZoneSameInstant(ZoneOffset.UTC)), Timestamp.valueOf(now));
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
