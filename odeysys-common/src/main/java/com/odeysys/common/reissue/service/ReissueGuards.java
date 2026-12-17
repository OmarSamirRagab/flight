package com.odeysys.common.reissue.service;

import com.odeysys.common.bookingdetails.repository.BookingActionsRepository;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.InternalServerException;
import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import com.odeysys.common.reissue.ReissueMessages;
import com.odeysys.common.reissue.ReissueRule;
import com.odeysys.common.reissue.client.ReissueSuppliers;
import com.odeysys.common.reissue.model.ReissueActor;
import com.odeysys.common.reissue.model.ReissueBooking;
import com.odeysys.common.reissue.repository.ReissueLockStore;
import com.odeysys.common.reissue.repository.ReissueRepository;
import com.odeysys.common.settings.service.SystemSettingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Legacy {@code ReissueGuards}: the checks every reissue step runs again, so nothing the browser kept from an earlier
 * step decides whether a booking may be reissued.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReissueGuards {

    static final String ENABLE_AUTO_REISSUE_PORTAL = "ENABLE_AUTO_REISSUE_PORTAL";
    private static final int BOOKED = 2;
    private static final int ONLINE = 0;
    private static final int TICKETED_DOCUMENT = 2;
    /** Cancellation, amendment, refund and void requested. */
    private static final Set<Integer> OPEN_REQUESTS = Set.of(12, 13, 14, 15);

    private final ReissueRepository repository;
    private final BookingDetailsRepository bookings;
    private final BookingActionsRepository actions;
    private final SystemSettingService settings;
    private final ReissueLockStore locks;
    private final SupplierAccountRepository accounts;

    /** What the checks established for one request. */
    public record Context(ReissueActor actor, ReissueBooking booking, boolean supplierCapable) {}

    /**
     * 404 for an unknown booking, 401 for another agency's, the first failed rule (403/409), 409 while another user
     * holds the reissue lock.
     */
    public Context guard(String bookingRef, ReissueActor actor) {
        ReissueBooking booking = load(bookingRef);
        String agencyId = booking.book().agencyId();
        if (agencyId == null || actor.agencyCode() == null || !agencyId.trim().equalsIgnoreCase(actor.agencyCode())) {
            throw LegacyErrorModelException.unauthorized();
        }
        ReissueRule rule;
        try {
            rule = evaluate(booking);
        } catch (RuntimeException e) {
            log.error("[ReissueGuards][guard] booking={} rule lookup failed", bookingRef, e);
            throw new InternalServerException("reissue rule lookup failed");
        }
        if (!rule.isReissuable()) {
            throw rule.toException();
        }
        if (locks.heldByAnotherUser(bookingRef, actor.userId())) {
            throw new ConflictException(ReissueMessages.BOOKING_LOCKED_BY_ANOTHER_USER);
        }
        return new Context(actor, booking, ReissueSuppliers.autoReissueAllowed(booking.book().supplierName()));
    }

    ReissueBooking load(String bookingRef) {
        if (bookingRef == null || bookingRef.isBlank()) {
            throw new NotFoundException(ReissueMessages.BOOKING_NOT_FOUND);
        }
        ReissueRepository.BookRow book = repository.book(bookingRef)
                .orElseThrow(() -> new NotFoundException(ReissueMessages.BOOKING_NOT_FOUND));
        List<Integer> ids = List.of(book.id());
        return new ReissueBooking(book, repository.ndcResponseId(book.id()).orElse(null), bookings.segments(ids),
                bookings.legs(ids), bookings.passengers(ids), bookings.paxSegments(ids), bookings.invoices(ids));
    }

    /** Legacy {@code evaluate} for the portal: the first rule the booking fails, in legacy order. */
    ReissueRule evaluate(ReissueBooking booking) {
        ReissueRepository.BookRow book = booking.book();
        if (!settings.isActionEnabled(ENABLE_AUTO_REISSUE_PORTAL)) {
            return ReissueRule.AUTO_REISSUE_DISABLED;
        }
        if (book.bookingStatus() != BOOKED) {
            return ReissueRule.NOT_BOOKED;
        }
        if (book.bookingType() != ONLINE) {
            return ReissueRule.NOT_ONLINE;
        }
        Integer agentStatus = repository.agentBookingStatus(book.bookingRefNo()).orElse(null);
        if (agentStatus == null || agentStatus != TICKETED_DOCUMENT) {
            return agentStatus != null && OPEN_REQUESTS.contains(agentStatus) ? ReissueRule.OPEN_REQUEST
                    : ReissueRule.NOT_TICKETED_DOCUMENT;
        }
        if (actions.hasRefundRequest(book.bookingRefNo())) {
            return ReissueRule.ALREADY_REFUNDED;
        }
        int pccId = booking.pccId();
        if (pccId <= 0) {
            return ReissueRule.NO_CREDENTIAL;
        }
        if (!actions.isAutoReissueCredential(organization(book), pccId)) {
            return ReissueRule.CREDENTIAL_NOT_ALLOWED;
        }
        return actions.isAutoReissued(book.bookingRefNo()) ? ReissueRule.ALREADY_REISSUED : ReissueRule.REISSUABLE;
    }

    /**
     * The credential the booking was made with, while it is still assigned to the agency (legacy took it from the
     * session's supplier list by PCC id).
     */
    public Optional<SupplierAccount> account(ReissueBooking booking) {
        int pccId = booking.pccId();
        if (pccId <= 0 || !accounts.findAssignedCredentials(organization(booking.book()), booking.book().supplierName())
                .contains(pccId)) {
            return Optional.empty();
        }
        return accounts.findAccount(pccId);
    }

    private static String organization(ReissueRepository.BookRow book) {
        String agencyId = book.agencyId();
        return agencyId != null && !agencyId.isBlank() && !"null".equalsIgnoreCase(agencyId.trim())
                ? agencyId : book.branchId();
    }
}
