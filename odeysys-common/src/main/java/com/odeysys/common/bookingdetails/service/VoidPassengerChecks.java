package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.model.RefundBooking;
import com.odeysys.common.bookingdetails.model.RefundBooking.Ticket;
import com.odeysys.common.error.exception.BadRequestException;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * Passenger selection rules of a void, shared with the online refund: legacy {@code VoidPassengerChecks}. A passenger's
 * status is the one of its ticket on the first journey, as legacy procedure {@code GET_PASSENGER_DETAILS} gave it.
 */
final class VoidPassengerChecks {

    static final String DUPLICATES =
            "Passenger(s) %s are selected more than once. Select each passenger once and try again.";
    static final String NOT_IN_BOOKING = "Passengers %s are not in booking %s.";
    static final String NOT_VOIDABLE =
            "Passenger(s) %s are already cancelled and cannot be voided. Please deselect them and try again.";
    static final String ALL_REQUIRED =
            "A void must include all passengers of the booking. Please also select passenger(s) %s and try again.";
    /** Cancelled, voided, refunded. */
    private static final Set<Integer> CLOSED = Set.of(RefundBooking.CANCELLED, 12, 13);

    private VoidPassengerChecks() {
    }

    static void noDuplicates(List<Integer> selected) {
        Set<Integer> seen = new HashSet<>();
        refuse(selected, no -> !seen.add(no), DUPLICATES);
    }

    static void inBooking(RefundBooking booking, Collection<Integer> selected) {
        Set<Integer> unknown = new TreeSet<>(selected);
        firstJourney(booking).forEach(t -> unknown.remove(t.passengerNo()));
        if (!unknown.isEmpty()) {
            throw new BadRequestException(String.format(NOT_IN_BOOKING, unknown, booking.bookingRef()));
        }
    }

    static void voidable(RefundBooking booking, Collection<Integer> selected) {
        active(booking, selected, NOT_VOIDABLE);
    }

    /** @param message with a placeholder for the passengers already cancelled, voided or refunded */
    static void active(RefundBooking booking, Collection<Integer> selected, String message) {
        refuse(firstJourney(booking).stream().filter(VoidPassengerChecks::isClosed).map(Ticket::passengerNo).toList(),
                selected::contains, message);
    }

    /** No partial void online: every passenger still voidable must be selected. */
    static void allSelected(RefundBooking booking, Collection<Integer> selected) {
        refuse(firstJourney(booking).stream().filter(t -> !isClosed(t)).map(Ticket::passengerNo).toList(),
                no -> !selected.contains(no), ALL_REQUIRED);
    }

    private static boolean isClosed(Ticket ticket) {
        return CLOSED.contains(ticket.status());
    }

    private static List<Ticket> firstJourney(RefundBooking booking) {
        return booking.tickets().stream()
                .filter(t -> t.segmentRefNo() == 1 && booking.passenger(t.passengerNo()).isPresent()).toList();
    }

    private static void refuse(Collection<Integer> passengerNos, Predicate<Integer> refused, String message) {
        Set<Integer> found = new TreeSet<>();
        for (Integer passengerNo : passengerNos) {
            if (refused.test(passengerNo)) {
                found.add(passengerNo);
            }
        }
        if (!found.isEmpty()) {
            throw new BadRequestException(String.format(message, found));
        }
    }
}
