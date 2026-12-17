package com.odeysys.portal.booking.service;

import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.service.ConfirmedFlightLoader;
import com.odeysys.common.importpnr.model.ImportPnrSession;
import com.odeysys.common.importpnr.model.ImportedPnr;
import com.odeysys.common.importpnr.service.ImportPnrService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.ImportPnrResponse;
import com.odeysys.portal.booking.dto.SearchPnrRequest;
import com.odeysys.portal.flight.dto.OffersResponse;
import com.odeysys.portal.flight.service.FlightSearchPortalService;
import com.odeysys.portal.flight.service.SearchResponseMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * {@code POST /v2/booking/search-pnr}, {@code import-pnr-pricing} and {@code pay-import-pnr} (legacy
 * {@code ImportPnrServicePortalV2Impl}). Suppliers are reached through connector beans; a supplier without one ends in
 * a clean conflict that names it.
 */
@Service
@RequiredArgsConstructor
public class ImportPnrPortalService {

    static final String MSG_NOT_AUTHORIZED = "Not authorized";
    static final String MSG_PNR_REQUIRED = "PNR IS REQUIRED !";
    static final String MSG_PCC_REQUIRED = "PCC IS REQUIRED !";
    /** Legacy {@code TitleDto}; any other title failed the whole import. */
    private static final Set<String> TITLES = Set.of("MR", "MRS", "MS", "MISS", "MSTR", "INFANT");

    private final ImportPnrService imports;
    private final SearchResponseMapper responseMapper;

    public ImportPnrResponse search(PortalSessionUser user, SearchPnrRequest request) {
        allowed(user);
        if (request == null || request.pnr() == null || request.pnr().isBlank()) {
            throw new BadRequestException(MSG_PNR_REQUIRED);
        }
        if (request.pccId() == null) {
            throw new BadRequestException(MSG_PCC_REQUIRED);
        }
        ImportPnrService.Imported imported = imports.search(FlightSearchPortalService.searcher(user),
                user.getBranchCode(), request.pnr(), request.pccId());
        ImportPnrSession session = imported.session();
        return ImportPnrResponse.of(offers(user, session),
                session.pnr().passengers().stream().map(ImportPnrPortalService::passenger).toList(),
                imported.token(), session.pnr().ticketed());
    }

    /** Pricing and paying are not ported yet. */
    public Void withToken(PortalSessionUser user, String token) {
        allowed(user);
        if (token == null || token.isBlank()) {
            throw new LegacyErrorModelException(400, PassengerDetailsPortalService.MSG_INVALID_PARAMS);
        }
        throw ConfirmedFlightLoader.gone();
    }

    private OffersResponse offers(PortalSessionUser user, ImportPnrSession session) {
        return responseMapper.mapOffers(Map.of(UUID.randomUUID().toString(), session.flight().offer()),
                session.flight().tripType(), user.getRoundUpStatus(), user.getActualDecimalCount(), BigDecimal.ZERO);
    }

    private static ImportPnrResponse.Passenger passenger(ImportedPnr.Passenger passenger) {
        String title = passenger.title() == null ? "" : passenger.title().trim().toUpperCase(Locale.ROOT);
        return new ImportPnrResponse.Passenger(TITLES.contains(title) ? title : null,
                new ImportPnrResponse.Name(passenger.firstName(), null, passenger.lastName()),
                passenger.birthDate() == null ? null : passenger.birthDate().toString(), passenger.type().name(),
                passenger.age());
    }

    /** Legacy {@code importPnrAllowed}: the agency's {@code TT_ORGANIZATION.IMPORT_PNR}. */
    private static void allowed(PortalSessionUser user) {
        if (user == null || !user.isImportPnr()) {
            throw new LegacyErrorModelException(401, MSG_NOT_AUTHORIZED);
        }
    }
}
