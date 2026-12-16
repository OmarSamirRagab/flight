package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.dto.ItineraryItem.Actions;
import com.odeysys.common.bookingdetails.dto.ItineraryItem.Passenger;
import com.odeysys.common.bookingdetails.repository.BookingActionsRepository;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.FlightBookRow;
import com.odeysys.common.settings.service.SystemSettingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * The portal's action buttons of one booking and what each passenger allows: legacy {@code buildBookingDetailsActions},
 * {@code isFullRefundAllowed}, {@code voidTicketService.isVoidAllowed}, {@code applyPassengerActionEligibility} and
 * {@code isReleasePnrAllowed}. A lookup that fails hides its button.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BookingActionsService {

    static final String ENABLE_AUTO_REISSUE_PORTAL = "ENABLE_AUTO_REISSUE_PORTAL";
    private static final int BOOKED = 2;
    private static final int CANCELLED = 8;
    private static final int VOIDED = 12;
    /** Cancelled, voided, refunded. */
    private static final Set<Integer> CLOSED_STATUSES = Set.of(CANCELLED, VOIDED, 13);
    private static final int ONLINE = 0;
    private static final int MANUAL = 2;
    private static final int AGENT_TICKETED = 2;
    private static final int REFUND_REJECTED = 7;

    private final BookingActionsRepository repository;
    private final VoidEligibilityService voidEligibility;
    private final SystemSettingService settings;

    public record Result(Actions actions, List<Passenger> passengers) {}

    /** @param passengers with their final refund status */
    public Result actions(BookingRows booking, int agentBookingStatus, List<Passenger> passengers) {
        FlightBookRow book = booking.book();
        Set<Integer> blocked = refundedOrInProgress(book.bookingRefNo());
        boolean refundAllowed = isFullRefundAllowed(book);
        boolean voidAllowed = blocked != null && voidEligibility.isAllowed(booking)
                && hasVoidablePassenger(booking, passengers, blocked);

        List<Passenger> result = passengers.stream().map(p -> {
            boolean free = blocked != null && !blocked.contains(p.passengerNo());
            boolean active = free && !CLOSED_STATUSES.contains(p.bookingStatus());
            return p.withActions(voidAllowed && active, free && p.bookingStatus() == CANCELLED
                    && !Objects.equals(p.refundStatus(), REFUND_REJECTED), refundAllowed && active);
        }).toList();

        boolean showViewTicket = book.bookingStatus() == BOOKED && book.bookingType() != MANUAL;
        // While the void button is shown, the agent voids instead of refunding.
        boolean showAutoRefund = !voidAllowed && result.stream().anyMatch(Passenger::autoRefundAllowed);
        return new Result(new Actions(showViewTicket, false, canAutoReissue(booking, agentBookingStatus), false, false,
                false, false, false, false, false, showAutoRefund,
                result.stream().anyMatch(Passenger::refundAllowed), false, voidAllowed, false,
                isReleasePnrAllowed(booking)), result);
    }

    /** Null when the lookup fails: then no passenger may be voided or refunded. */
    private Set<Integer> refundedOrInProgress(String bookingRefNo) {
        try {
            return repository.refundedOrInProgressPassengers(bookingRefNo);
        } catch (RuntimeException e) {
            log.error("[BookingActionsService][refundedOrInProgress] booking={} not read", bookingRefNo, e);
            return null;
        }
    }

    boolean isFullRefundAllowed(FlightBookRow book) {
        return SupplierAfterSales.fullRefund(book.supplierName())
                && VoidEligibilityService.ACTIVE_STATUSES.contains(book.bookingStatus())
                && book.bookingType() != MANUAL
                && allowed("refund", book, () -> !repository.isReissueRelated(book.bookingRefNo())
                        && repository.isAgencyRefundAllowed(book.agencyId()));
    }

    /**
     * Legacy read the passengers from procedure {@code GET_PASSENGER_DETAILS}: those ticketed on the first journey of
     * a booking with an invoice, with their ticket status there.
     */
    private static boolean hasVoidablePassenger(BookingRows booking, List<Passenger> passengers, Set<Integer> blocked) {
        return !booking.invoices().isEmpty() && booking.segments().stream().anyMatch(s -> s.segmentNo() == 1)
                && booking.paxSegments().stream().anyMatch(row -> row.segmentRefNo() == 1
                        && !blocked.contains(row.passengerNo())
                        && !CLOSED_STATUSES.contains(row.ticketBookingStatus())
                        && passengers.stream().anyMatch(p -> p.passengerNo() == row.passengerNo()));
    }

    private boolean canAutoReissue(BookingRows booking, int agentBookingStatus) {
        FlightBookRow book = booking.book();
        int credentialId = booking.credentialId();
        if (book.bookingStatus() != BOOKED || book.bookingType() != ONLINE || agentBookingStatus != AGENT_TICKETED
                || credentialId == 0) {
            return false;
        }
        String organization = VoidEligibilityService.isNoOrganization(book.agencyId()) ? book.branchId()
                : book.agencyId();
        return allowed("autoReissue", book, () -> settings.isActionEnabled(ENABLE_AUTO_REISSUE_PORTAL)
                && !repository.hasRefundRequest(book.bookingRefNo())
                && repository.isAutoReissueCredential(organization, credentialId)
                && !repository.isAutoReissued(book.bookingRefNo()));
    }

    private boolean isReleasePnrAllowed(BookingRows booking) {
        FlightBookRow book = booking.book();
        return book.bookingStatus() == VOIDED && book.bookingType() != MANUAL
                && SupplierAfterSales.releasePnr(book.supplierName())
                && !booking.paxSegments().isEmpty()
                && booking.paxSegments().stream().allMatch(p -> CLOSED_STATUSES.contains(p.ticketBookingStatus()))
                && !booking.segments().isEmpty() && booking.segments().getFirst().spPnr() != null
                && !booking.segments().getFirst().spPnr().isBlank()
                && allowed("releasePnr", book, () -> !repository.isPnrReleased(book.bookingRefNo()));
    }

    private static boolean allowed(String action, FlightBookRow book, BooleanSupplier check) {
        try {
            return check.getAsBoolean();
        } catch (RuntimeException e) {
            log.error("[BookingActionsService][{}] booking={} check failed, action hidden", action,
                    book.bookingRefNo(), e);
            return false;
        }
    }
}
