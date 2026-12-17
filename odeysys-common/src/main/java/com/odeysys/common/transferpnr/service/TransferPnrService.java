package com.odeysys.common.transferpnr.service;

import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.error.legacy.LegacyMessageException;
import com.odeysys.common.flight.service.PayAfterHoldService;
import com.odeysys.common.transferpnr.repository.TransferPnrRepository;
import com.odeysys.common.transferpnr.repository.TransferPnrRepository.PnrBooking;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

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
