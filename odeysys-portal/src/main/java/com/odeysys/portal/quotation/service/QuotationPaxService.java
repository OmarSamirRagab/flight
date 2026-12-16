package com.odeysys.portal.quotation.service;

import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.quotation.dto.QuotationPax;
import com.odeysys.portal.quotation.repository.QuotationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Quote client lookups of the send/save quote dialog: port of legacy {@code PaxServiceV2Impl.getAllPassengers} and
 * {@code validatePassenger}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QuotationPaxService {

    static final String MSG_MIN_CHARS = "Name must be a minimum of 3 characters.";
    static final String MSG_VALIDATE_FAILED = "Failed to validate passenger information";

    private final QuotationRepository repository;

    /**
     * {@code GET /v2/quotation/get-all-passengers}: the branch's active travellers whose first name contains the
     * keyword. Legacy quirk kept: the length check counts spaces, but the name filter is applied only when the
     * trimmed keyword still has 3 characters (so {@code "  a"} lists every traveller of the branch).
     */
    public List<QuotationPax> allPassengers(PortalSessionUser user, String keyword) {
        if (keyword == null || keyword.length() < 3) {
            // Legacy BadRequestExc (a missing keyword failed with a 500 there).
            throw LegacyApiException.badRequest(MSG_MIN_CHARS);
        }
        String trimmed = keyword.trim();
        return repository.findActivePax(user.getAgencyCode(), user.getBranchCode(),
                        trimmed.length() >= 3 ? trimmed : null).stream()
                .map(pax -> new QuotationPax(pax.firstName(), pax.lastName(),
                        Collections.singletonList(pax.email()), pax.phoneCode() + "-" + pax.phone(),
                        pax.nationality(), false))
                .toList();
    }

    /**
     * {@code POST /v2/quotation/validate-passenger}: true when the agency branch already has a traveller with the
     * first e-mail and the first name. As legacy, the phone must be {@code <code>-<number>} and an e-mail must be
     * given, otherwise 404 {@code ErrorModel} "Failed to validate passenger information".
     */
    public boolean validate(PortalSessionUser user, QuotationPax pax) {
        if (pax == null || pax.phone() == null || pax.phone().split("-").length < 2 || pax.email() == null
                || pax.email().isEmpty()) {
            throw new LegacyErrorModelException(404, MSG_VALIDATE_FAILED);
        }
        String email = pax.email().getFirst();
        if (email == null || pax.firstName() == null) {
            return false;
        }
        return repository.paxExists(email.trim().toLowerCase(Locale.ROOT),
                pax.firstName().trim().toLowerCase(Locale.ROOT), user.getAgencyCode(), user.getBranchCode());
    }
}
