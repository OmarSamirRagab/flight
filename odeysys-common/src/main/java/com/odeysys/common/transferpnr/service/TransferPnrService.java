package com.odeysys.common.transferpnr.service;

import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.error.legacy.LegacyMessageException;
import com.odeysys.common.transferpnr.repository.TransferPnrRepository;
import com.odeysys.common.transferpnr.repository.TransferPnrRepository.PnrBooking;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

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
    /** Legacy {@code TransferPnrConstants.AGENCY_USER}: only agency users take part in transfers. */
    static final int AGENCY_USER = 3;

    private final TransferPnrRepository repository;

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

    /** Legacy {@code transferPnrAllowed}: the agency's transfer option, checked on every call. */
    static void allowed(Caller caller) {
        if (caller == null || !caller.transferAllowed()) {
            throw new LegacyErrorModelException(401, MSG_NOT_AUTHORIZED);
        }
    }
}
