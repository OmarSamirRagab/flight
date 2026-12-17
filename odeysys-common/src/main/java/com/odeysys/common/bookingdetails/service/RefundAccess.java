package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.model.RefundBooking;
import com.odeysys.common.bookingdetails.repository.BookingActionsRepository;
import com.odeysys.common.bookingdetails.repository.RefundBookingRepository.Header;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.InternalServerException;
import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** Checks shared by void and refund before the supplier is called; each one refuses when it cannot be made. */
@Slf4j
@Component
@RequiredArgsConstructor
public class RefundAccess {

    static final String FLIGHT_NOT_FOUND = "Flight booking %s was not found.";
    static final String REFUNDED_OR_IN_PROGRESS = "Passenger(s) %s already refunded or have a refund pending or in "
            + "progress. Please deselect them and try again.";
    static final String SUPPLIER_NOT_CONFIGURED = "Unable to execute the operation. The supplier is no longer "
            + "available for this Branch/Agency. Please contact support for assistance.";
    static final String CREDENTIAL_NOT_CONFIGURED = "Unable to execute the operation. The supplier credential used for "
            + "this booking is no longer configured for this Branch/Agency. Please contact support for assistance.";

    private final RefundBookingService bookings;
    private final BookingActionsRepository actions;
    private final SupplierAccountRepository accounts;

    /** The agent asking for a void or refund. */
    public record Agent(int userId, String name, String agencyCode, String correlationId) {}

    /** The booking, only for its own agency. */
    Header header(int flightId, Agent agent) {
        Header header = bookings.header(flightId)
                .orElseThrow(() -> new NotFoundException(String.format(FLIGHT_NOT_FOUND, flightId)));
        if (header.agencyId() == null || header.agencyId().isBlank()
                || !header.agencyId().equals(agent.agencyCode())) {
            throw LegacyErrorModelException.unauthorized();
        }
        return header;
    }

    /** Refuses when the check itself fails: the passengers might be refunded twice. */
    void notRefundedOrInProgress(String bookingRef, Collection<Integer> passengerNos, String checkFailed) {
        Set<Integer> blocked;
        try {
            blocked = new TreeSet<>(actions.refundedOrInProgressPassengers(bookingRef));
        } catch (RuntimeException e) {
            log.error("[RefundAccess][notRefundedOrInProgress] booking={} not checked, refused", bookingRef, e);
            throw new InternalServerException(checkFailed);
        }
        blocked.retainAll(passengerNos);
        if (!blocked.isEmpty()) {
            throw new ConflictException(String.format(REFUNDED_OR_IN_PROGRESS, blocked));
        }
    }

    /** The credential the booking was made with, while it is still the agency's. Legacy tried every one it had. */
    SupplierAccount account(RefundBooking booking) {
        List<Integer> assigned = accounts.findAssignedCredentials(booking.book().agencyId(),
                booking.book().supplierName());
        if (assigned.isEmpty()) {
            throw new ConflictException(SUPPLIER_NOT_CONFIGURED);
        }
        int credentialId = booking.credentialId();
        if (credentialId == 0 && assigned.size() == 1) {
            credentialId = assigned.getFirst();
        }
        if (!assigned.contains(credentialId)) {
            throw new ConflictException(CREDENTIAL_NOT_CONFIGURED);
        }
        return accounts.findAccount(credentialId)
                .orElseThrow(() -> new ConflictException(CREDENTIAL_NOT_CONFIGURED));
    }
}
