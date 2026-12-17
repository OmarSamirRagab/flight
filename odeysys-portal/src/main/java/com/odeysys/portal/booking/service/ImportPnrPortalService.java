package com.odeysys.portal.booking.service;

import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import com.odeysys.common.flight.service.ConfirmedFlightLoader;
import com.odeysys.common.flight.service.FlightSearchService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.SearchPnrRequest;
import com.odeysys.portal.flight.service.FlightSearchPortalService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * {@code POST /v2/booking/search-pnr}, {@code import-pnr-pricing} and {@code pay-import-pnr} (legacy
 * {@code ImportPnrServicePortalV2Impl}). Legacy reads and reprices the PNR only through the direct Sabre, Amadeus,
 * Galileo and AirBlue connectors of the ESB; this application has NDC connectors only, so no PNR can be imported
 * yet. The agency, the request and the PCC are checked as legacy does, then the search ends with a clean conflict
 * that names the supplier. As the search never hands out a token, pricing and paying answer that the flight is no
 * longer available.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ImportPnrPortalService {

    static final String MSG_NOT_AUTHORIZED = "Not authorized";
    static final String MSG_PNR_REQUIRED = "PNR IS REQUIRED !";
    static final String MSG_PCC_REQUIRED = "PCC IS REQUIRED !";
    static final String MSG_PCC_NOT_SUPPORTED = "Organization does not support this pcc";
    static final String MSG_NOT_AVAILABLE = "Import PNR is not available for %s yet.";

    private final SupplierAccountRepository accounts;

    public Void search(PortalSessionUser user, SearchPnrRequest request) {
        allowed(user);
        if (request == null || request.pnr() == null || request.pnr().isBlank()) {
            throw new BadRequestException(MSG_PNR_REQUIRED);
        }
        if (request.pccId() == null) {
            throw new BadRequestException(MSG_PCC_REQUIRED);
        }
        FlightSearchService.Searcher searcher = FlightSearchPortalService.searcher(user);
        SupplierAccount account = accounts.findSearchAccounts(searcher.agencyGroupId(), searcher.branchGroupId())
                .stream().filter(a -> a.credentialId() == request.pccId()).findFirst()
                .orElseThrow(() -> LegacyApiException.conflict(MSG_PCC_NOT_SUPPORTED));
        log.warn("[ImportPnrPortalService][search] agency={} pcc={} supplier={} refused: no import PNR connector",
                user.getAgencyCode(), account.credentialId(), account.supplierName());
        throw LegacyApiException.conflict(MSG_NOT_AVAILABLE.formatted(account.supplierName()));
    }

    /** Pricing and paying: only a token from {@link #search} could be valid, and it hands out none. */
    public Void withToken(PortalSessionUser user, String token) {
        allowed(user);
        if (token == null || token.isBlank()) {
            throw new LegacyErrorModelException(400, PassengerDetailsPortalService.MSG_INVALID_PARAMS);
        }
        throw ConfirmedFlightLoader.gone();
    }

    /** Legacy {@code importPnrAllowed}: the agency's {@code TT_ORGANIZATION.IMPORT_PNR}. */
    private static void allowed(PortalSessionUser user) {
        if (user == null || !user.isImportPnr()) {
            throw new LegacyErrorModelException(401, MSG_NOT_AUTHORIZED);
        }
    }
}
