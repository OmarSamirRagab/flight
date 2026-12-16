package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.model.ChargeRule;
import com.odeysys.common.bookingdetails.model.RefundAction;
import com.odeysys.common.bookingdetails.model.RefundBooking;
import com.odeysys.common.bookingdetails.model.RefundBooking.Ticket;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.AgentOrderRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.FlightBookRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.ProductRefRow;
import com.odeysys.common.bookingdetails.repository.OrderWorkflowRepository;
import com.odeysys.common.bookingdetails.repository.RefundBookingRepository;
import com.odeysys.common.bookingdetails.repository.RefundBookingRepository.Header;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** Loads a booking for a void or refund and cancels its tickets on our side once the supplier has. */
@Slf4j
@Service
@RequiredArgsConstructor
public class RefundBookingService {

    private static final int CANCELLED = 8;
    private static final int PARTIALLY_CANCELLED = 9;
    /** {@code TT_TS_AGENT_ORDER} and product statuses. */
    private static final int ORDER_CANCELLED = 9;
    private static final int ORDER_PARTIALLY_CANCELLED = 16;
    private static final int SEGMENT_CANCELLED = 9;

    private final RefundBookingRepository repository;
    private final BookingDetailsRepository bookings;
    private final OrderWorkflowRepository orders;

    public Optional<Header> header(int flightId) {
        return repository.header(flightId);
    }

    public RefundBooking load(Header header) {
        FlightBookRow book = bookings.flightBooks(header.orderId()).stream()
                .filter(b -> b.id() == header.flightId()).findFirst().orElseThrow(() ->
                        new IllegalStateException("Booking " + header.bookingRef() + " is not in its order"));
        List<Integer> id = List.of(book.id());
        return new RefundBooking(book, header.money(), bookings.passengers(id), bookings.segments(id),
                bookings.legs(id), repository.tickets(book.id()), bookings.invoices(id), bookings.ssrs(id));
    }

    /** No rule means no charge; a rule that cannot be read is an error, where legacy charged nothing. */
    public ChargeRule chargeRule(RefundBooking booking, RefundAction action) {
        return repository.chargeRule(bookings.branchCountryId(booking.book().branchId()), action)
                .orElse(ChargeRule.NONE);
    }

    /** The payment transaction shown on the refund and the wallet audit. */
    public String transactionId(RefundBooking booking) {
        return bookings.productRef(booking.bookingRef()).map(ProductRefRow::transactionId).orElse(null);
    }

    /** The passengers whose tickets are all cancelled now. */
    public Set<Integer> cancelledPassengers(int flightId) {
        return repository.tickets(flightId).stream()
                .collect(Collectors.groupingBy(Ticket::passengerNo, Collectors.reducing(true, Ticket::cancelled,
                        Boolean::logicalAnd)))
                .entrySet().stream().filter(e -> e.getValue()).map(e -> e.getKey()).collect(Collectors.toSet());
    }

    /**
     * Port of legacy {@code MyBookingHelper.processCancelTicket} and {@code MyBookingService.getNewFlightObject}: the
     * tickets, the passengers' extras, the booking, its journeys, the order with its queue history, and the open
     * cancellation requests.
     */
    @Transactional
    public void cancelLocally(RefundBooking booking, Collection<Ticket> tickets, int userId) {
        if (tickets.isEmpty()) {
            throw new IllegalArgumentException("No ticket to cancel");
        }
        Timestamp now = new Timestamp(System.currentTimeMillis());
        int flightId = booking.book().id();
        AgentOrderRow order = bookings.agentOrder(booking.book().orderId()).orElseThrow(() ->
                new IllegalStateException("Order " + booking.book().orderId() + " not found"));
        orders.lockOrder(order.id());
        tickets.forEach(t -> repository.cancelTicket(flightId, t.segmentRefNo(), t.passengerNo()));
        repository.cancelExtras(flightId, tickets.stream().map(Ticket::passengerNo).distinct().toList());
        boolean partial = repository.hasActiveTicket(flightId);
        if (repository.updateBookingStatus(flightId, partial ? PARTIALLY_CANCELLED : CANCELLED, userId, now) != 1) {
            throw new IllegalStateException("Booking " + booking.bookingRef() + " was not updated");
        }
        if (!partial) {
            repository.updateSegmentStatus(flightId, SEGMENT_CANCELLED);
        }
        int productStatus = partial ? ORDER_PARTIALLY_CANCELLED : ORDER_CANCELLED;
        repository.updateOrderStatus(order.id(), booking.bookingRef(), ORDER_CANCELLED, productStatus, userId, now);
        orders.insertQueueHistory(order.id(), booking.bookingRef(), productStatus, userId, now);
        repository.closeCancellationNotes(order.id(), booking.bookingRef());
        log.info("[RefundBookingService][cancelLocally] booking={} tickets={} partial={}", booking.bookingRef(),
                tickets.size(), partial);
    }

    @Transactional
    public void setVoidFlag(String bookingRef) {
        repository.setVoidFlag(bookingRef);
    }

    /** Voided / Partially Voided once the void is credited; only for a booking with the void flag. */
    @Transactional
    public void markVoided(String bookingRef, int userId) {
        repository.markBookingVoided(bookingRef);
        repository.markOrderVoided(bookingRef, userId, new Timestamp(System.currentTimeMillis()));
    }
}
