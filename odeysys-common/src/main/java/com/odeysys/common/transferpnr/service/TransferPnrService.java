package com.odeysys.common.transferpnr.service;

import com.odeysys.common.bookingpayment.model.Payer;
import com.odeysys.common.bookingpayment.model.PaymentMode;
import com.odeysys.common.error.exception.BookingFailedException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.error.legacy.LegacyMessageException;
import com.odeysys.common.flight.repository.HeldBookingRepository;
import com.odeysys.common.flight.repository.HeldBookingRepository.Book;
import com.odeysys.common.flight.repository.PayAfterHoldQuoteStore;
import com.odeysys.common.flight.service.ConfirmedFlightLoader;
import com.odeysys.common.flight.service.FlightSearchService;
import com.odeysys.common.flight.service.PayAfterHoldService;
import com.odeysys.common.transferpnr.repository.TransferPnrRepository;
import com.odeysys.common.transferpnr.repository.TransferPnrRepository.PnrBooking;
import com.odeysys.common.transferpnr.repository.TransferPnrRepository.TransferRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Transfer of a held booking from one agency to another: port of legacy {@code TransferPnrServiceV2Impl}. The sending
 * agency owns the booking; the target agency accepts it by paying it (or rejects it); the sender may cancel it.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TransferPnrService {

    public static final String MSG_NOT_AUTHORIZED = "Not authorized";
    public static final String MSG_PNR_NOT_FOUND = "PNR not found";
    public static final String MSG_AGENCY_NOT_FOUND = "Target Agency not found: ";
    public static final String MSG_NOT_ON_HOLD = "PNR should be on hold status to transfer";
    public static final String MSG_SAME_AGENCY = "The source agency and destination agency cannot be the same";
    public static final String MSG_REQUEST_EXISTS = "Request is Already Exist";
    public static final String MSG_LIMIT = "PNR exceed the maximum limit for transfer to agency: ";
    public static final String MSG_OTHER_COUNTRY = "Transfer isn\u2019t allowed for this Agency Code.";
    public static final String MSG_TARGET_NO_OPTION = "Target Agency doesn't have the transfer PNR option.";
    public static final String MSG_NOT_YOURS = "The user is not authorized to take action on this PNR.";
    public static final String MSG_SENT = "Transfer PNR successfully processed to agency: ";
    public static final String MSG_SEND_FAILED = "Transfer PNR failed to proceed to agency : ";
    public static final String MSG_NOT_SUPPORTED = "Transfer PNR is not available for %s bookings yet.";
    public static final String MSG_NO_REQUEST = "No Transfer PNR request found for this PNR: ";
    public static final String MSG_TICKET_PCC = "Ticketing PCC not found for the PNR from which it has been generated, "
            + "please update ticketing PCC and try again..!!";
    public static final String MSG_FAILED_UPDATE = "Failed to update status";
    public static final String MSG_STATUS_UPDATED = "Transfer pnr request status updated successfully";
    public static final String MSG_CURRENCY =
            "Transfer PNR is not available between agencies with different currencies yet.";
    static final String SETTING_LIMIT = "TRANSFER_PNR_REQUEST_LIMIT";
    static final String SETTING_OTHER_COUNTRY = "TRANSFER_PNR_TO_DIFFERENT_COUNTRY";
    /** The value the legacy migration sets for {@link #SETTING_LIMIT}. */
    static final int DEFAULT_LIMIT = 5;
    static final int ON_HOLD = 3;
    /** Legacy {@code TransferPnrConstants.AGENCY_USER}: only agency users take part in transfers. */
    static final int AGENCY_USER = 3;

    private final TransferPnrRepository repository;
    private final TransferPnrRequestWriter writer;
    private final PayAfterHoldService payAfterHold;
    private final HeldBookingRepository heldBookings;
    private final PayAfterHoldQuoteStore quotes;
    private final TransferPnrPayStarter payStarter;

    /**
     * Who calls: the session fields legacy reads.
     *
     * @param transferAllowed the agency's {@code TT_ORGANIZATION.TRANSFER_PNR} at login
     */
    public record Caller(int userId, int userType, String agencyCode, String branchCode, boolean transferAllowed) {
    }

    /**
     * {@code POST /v2/transfer-pnr/get-pnr-agency-details}: the agency that holds the PNR. Only shown to that agency
     * and to the target of a pending request of it; anyone else gets "PNR not found", as for an unknown PNR.
     */
    public String pnrAgency(Caller caller, String pnr) {
        allowed(caller);
        PnrBooking booking = repository.pnrExists(pnr) ? repository.findBooking(pnr).orElse(null) : null;
        if (booking == null || booking.agencyId() == null || "null".equals(booking.agencyId())) {
            throw LegacyMessageException.conflict(MSG_PNR_NOT_FOUND);
        }
        boolean owner = booking.agencyId().equalsIgnoreCase(caller.agencyCode());
        boolean target = repository.findPendingTarget(pnr).map(caller.agencyCode()::equalsIgnoreCase).orElse(false);
        if (!owner && !target) {
            log.warn("[TransferPnrService][pnrAgency] agency={} asked for a PNR of another agency", caller.agencyCode());
            throw LegacyMessageException.conflict(MSG_PNR_NOT_FOUND);
        }
        return booking.agencyId();
    }

    /** {@code POST /v2/transfer-pnr/check-target-agency}: whether the agency code exists. */
    public void checkTargetAgency(Caller caller, String agencyCode) {
        allowed(caller);
        if (agencyCode == null || !repository.agencyExists(agencyCode)) {
            throw LegacyMessageException.conflict(MSG_AGENCY_NOT_FOUND + agencyCode);
        }
    }

    /**
     * {@code POST /v2/transfer-pnr/send}: the owning agency offers its held booking to another agency. Legacy checks, in
     * its order, after the agency is checked to own the PNR (legacy checked ownership last). The request names the
     * sending agency; it must be the caller's. A booking the new application cannot pay (not NDC integration) is
     * refused before anything is saved.
     *
     * @return the legacy success message
     */
    public String send(Caller caller, String pnr, String fromAgency, String toAgency) {
        allowed(caller);
        PnrBooking booking = repository.pnrExists(pnr) ? repository.findBooking(pnr).orElse(null) : null;
        if (booking == null) {
            throw LegacyMessageException.conflict(MSG_PNR_NOT_FOUND);
        }
        if (caller.userType() != AGENCY_USER || booking.agencyId() == null
                || !booking.agencyId().equalsIgnoreCase(caller.agencyCode())
                || !caller.agencyCode().equalsIgnoreCase(fromAgency)) {
            log.warn("[TransferPnrService][send] agency={} user={} may not send booking={}", caller.agencyCode(),
                    caller.userId(), booking.bookingRef());
            throw LegacyMessageException.conflict(MSG_NOT_YOURS);
        }
        if (booking.bookingStatus() == null || booking.bookingStatus() != ON_HOLD) {
            throw LegacyMessageException.conflict(MSG_NOT_ON_HOLD);
        }
        if (!repository.agencyExists(toAgency)) {
            throw LegacyMessageException.conflict(MSG_AGENCY_NOT_FOUND + toAgency);
        }
        if (fromAgency.equalsIgnoreCase(toAgency)) {
            throw LegacyMessageException.conflict(MSG_SAME_AGENCY);
        }
        if (repository.pendingExists(pnr)) {
            throw LegacyMessageException.conflict(MSG_REQUEST_EXISTS);
        }
        if (repository.countRejected(pnr, fromAgency, toAgency) >= limit()) {
            throw LegacyMessageException.conflict(MSG_LIMIT + toAgency);
        }
        if (!"1".equals(repository.setting(SETTING_OTHER_COUNTRY).orElse(null))) {
            Optional<Integer> from = repository.countryOf(fromAgency);
            if (from.isEmpty() || !from.equals(repository.countryOf(toAgency))) {
                throw LegacyMessageException.conflict(MSG_OTHER_COUNTRY);
            }
        }
        if (!repository.transferOptionOn(toAgency)) {
            throw LegacyMessageException.conflict(MSG_TARGET_NO_OPTION);
        }
        if (!payAfterHold.supports(booking.supplierName())) {
            log.warn("[TransferPnrService][send] booking={} supplier {} cannot be paid here", booking.bookingRef(),
                    booking.supplierName());
            throw LegacyMessageException.conflict(MSG_NOT_SUPPORTED.formatted(booking.supplierName()));
        }
        try {
            writer.send(booking.bookingRef(), pnr, caller.agencyCode(), toAgency, caller.userId());
        } catch (DataAccessException e) {
            log.error("[TransferPnrService][send] booking={} to {} not saved", booking.bookingRef(), toAgency, e);
            throw LegacyMessageException.conflict(MSG_SEND_FAILED + toAgency);
        }
        log.info("[TransferPnrService][send] booking={} offered by {} to {}", booking.bookingRef(),
                caller.agencyCode(), toAgency);
        return MSG_SENT + toAgency;
    }

    /**
     * {@code PATCH /v2/transfer-pnr/update-request-status}: the target agency rejects the pending request, the sending
     * agency cancels it. Legacy let either agency set any status, ACCEPTED included (without payment); here a request
     * is accepted only by paying it.
     *
     * @param status {@link TransferPnrRepository#REJECTED} or {@link TransferPnrRepository#CANCELLED}
     * @return the legacy success message
     */
    public String updateStatus(Caller caller, String pnr, Integer status) {
        allowed(caller);
        TransferRequest request = repository.findPending(pnr)
                .orElseThrow(() -> LegacyMessageException.conflict(MSG_PNR_NOT_FOUND));
        boolean allowedChange = status != null && switch (status) {
            case TransferPnrRepository.REJECTED -> caller.agencyCode().equalsIgnoreCase(request.toAgency());
            case TransferPnrRepository.CANCELLED -> caller.agencyCode().equalsIgnoreCase(request.fromAgency());
            default -> false;
        };
        if (!allowedChange) {
            log.warn("[TransferPnrService][updateStatus] agency={} may not set status {} on request {}",
                    caller.agencyCode(), status, request.id());
            throw LegacyMessageException.conflict(MSG_FAILED_UPDATE);
        }
        int changed;
        try {
            changed = repository.closePending(request.id(), status, caller.userId());
        } catch (org.springframework.dao.DataAccessException e) {
            log.error("[TransferPnrService][updateStatus] request {} not updated", request.id(), e);
            throw LegacyMessageException.conflict(MSG_FAILED_UPDATE);
        }
        if (changed != 1) {
            throw LegacyMessageException.conflict(MSG_FAILED_UPDATE);
        }
        log.info("[TransferPnrService][updateStatus] request {} of booking={} set to {} by {}", request.id(),
                request.bookingRef(), status, caller.agencyCode());
        return MSG_STATUS_UPDATED;
    }

    /** A pending request as one of its two agencies sees it, priced for that agency. */
    public record View(TransferRequest request, boolean requestOwner, PayAfterHoldService.Quote quote) {
    }

    /**
     * {@code POST /v2/transfer-pnr/get-pnr-transfer-request}: the pending request of a PNR, for the sending or the
     * target agency, with the booking priced again for the caller's agency without agent markup (legacy
     * {@code callPayAfterHoldFareConfirm(..., isTransferPnr = true)}). The caller needs an account with the booking's
     * PCC, as legacy {@code validateTicketPccNew}. The price token is the one {@code process-make-transfer-pnr} pays.
     */
    public View view(Caller caller, FlightSearchService.Searcher searcher, String pnr) {
        allowed(caller);
        TransferRequest request = pendingFor(caller, pnr);
        boolean owner = caller.agencyCode().equalsIgnoreCase(request.fromAgency());
        Book book = payable(request, searcher);
        PayAfterHoldService.Quote quote = payAfterHold.quoteBook(searcher, book, BigDecimal.ZERO,
                () -> LegacyMessageException.conflict(MSG_TICKET_PCC));
        return new View(request, owner, quote);
    }

    /**
     * {@code POST /v2/transfer-pnr/process-make-transfer-pnr}: the target agency accepts the request by paying the price
     * it was shown ({@link #view}); its wallet or card pays, the sending agency is neither charged nor credited. The
     * request is claimed, the booking handed over and the payment started in one transaction
     * ({@link TransferPnrPayStarter}), after the wallet or the bank was checked and before anything is charged; the
     * supplier then tickets the hold through the pay-after-hold flow. A payment that stops before the supplier is asked
     * leaves the booking on hold with the target agency, which can pay it from its bookings.
     *
     * @param owner the caller's agency, branch, user, e-mail and currency
     */
    public PayAfterHoldService.Paid pay(Caller caller, TransferPnrRepository.NewOwner owner,
                                        FlightSearchService.Searcher searcher, Payer payer, String token,
                                        PaymentMode mode, BigDecimal surchargePercent, String returnUrl,
                                        String cancelUrl) {
        allowed(caller);
        PayAfterHoldQuoteStore.Quote quote = quotes.find(token, searcher.agencyCode(), searcher.userId())
                .orElseThrow(ConfirmedFlightLoader::gone);
        Book book = heldBookings.findBook(quote.flightBookId()).orElseThrow(ConfirmedFlightLoader::gone);
        TransferRequest request = repository.findPendingByBookingRef(book.bookingRef()).orElse(null);
        if (request == null || caller.userType() != AGENCY_USER
                || !caller.agencyCode().equalsIgnoreCase(request.toAgency())) {
            log.warn("[TransferPnrService][pay] agency={} may not pay booking={}", caller.agencyCode(),
                    book.bookingRef());
            throw new BookingFailedException(MSG_NOT_YOURS, null, null);
        }
        payable(request, searcher);
        return payAfterHold.payQuoted(searcher, payer, token, book.id(), mode, surchargePercent, returnUrl, cancelUrl,
                (p, b, offer, agentMarkup, m, amounts, extras) -> payStarter.start(request, owner, p, b, offer,
                        agentMarkup, m, amounts, extras));
    }

    /** The pending request of the PNR when the caller is an agency user of one of its two agencies. */
    TransferRequest pendingFor(Caller caller, String pnr) {
        if (!repository.pnrExists(pnr)) {
            throw LegacyMessageException.conflict(MSG_PNR_NOT_FOUND);
        }
        TransferRequest request = repository.findPending(pnr)
                .orElseThrow(() -> LegacyMessageException.conflict(MSG_NO_REQUEST + pnr));
        boolean party = caller.userType() == AGENCY_USER && (caller.agencyCode().equalsIgnoreCase(request.fromAgency())
                || caller.agencyCode().equalsIgnoreCase(request.toAgency()));
        if (!party) {
            log.warn("[TransferPnrService][pendingFor] agency={} is not a party of request {}", caller.agencyCode(),
                    request.id());
            throw LegacyMessageException.conflict(MSG_PNR_NOT_FOUND);
        }
        return request;
    }

    /** The booking of the request, when this application can price and pay it for the caller's agency. */
    Book payable(TransferRequest request, FlightSearchService.Searcher searcher) {
        Book book = repository.findBookId(request.bookingRef()).flatMap(heldBookings::findBook)
                .orElseThrow(() -> LegacyMessageException.conflict(MSG_PNR_NOT_FOUND));
        if (!payAfterHold.supports(book.supplierName())) {
            throw LegacyMessageException.conflict(MSG_NOT_SUPPORTED.formatted(book.supplierName()));
        }
        if (book.currency() == null || !book.currency().equalsIgnoreCase(searcher.agencyCurrency())) {
            log.warn("[TransferPnrService][payable] booking={} in {} cannot be priced for {} in {}", book.bookingRef(),
                    book.currency(), searcher.agencyCode(), searcher.agencyCurrency());
            throw LegacyMessageException.conflict(MSG_CURRENCY);
        }
        return book;
    }

    /** Legacy {@code Integer.valueOf(setting)}; a missing or unreadable value is the migration's 5. */
    private int limit() {
        try {
            return repository.setting(SETTING_LIMIT).map(String::trim).map(Integer::valueOf).orElse(DEFAULT_LIMIT);
        } catch (NumberFormatException e) {
            return DEFAULT_LIMIT;
        }
    }

    /** Legacy {@code transferPnrAllowed}: the agency's transfer option, checked on every call. */
    static void allowed(Caller caller) {
        if (caller == null || !caller.transferAllowed()) {
            throw new LegacyErrorModelException(401, MSG_NOT_AUTHORIZED);
        }
    }
}
