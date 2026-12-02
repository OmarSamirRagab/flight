package com.odeysys.portal.flight.search;

import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.search.FlightUpsellService;
import com.odeysys.portal.auth.session.PortalSessionUser;
import com.odeysys.portal.flight.search.FlightSearchDtos.UpsellingRequest;
import com.odeysys.portal.flight.search.FlightSearchDtos.UpsellingResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * {@code POST /Booking2/flight-search/get-upselling-flights}: port of legacy {@code UpsellingAppServiceImpl}.
 * Unsupported supplier: {@code {"upsellingSupported":false}}; expired or failing offer: legacy 409 message.
 */
@Slf4j
@Service
public class FlightUpsellPortalService {

    static final String MSG_NOT_AVAILABLE = "Sorry, the selected flight is no longer available for booking.";

    private final FlightUpsellService upsellService;
    private final SearchResponseMapper responseMapper;
    private final boolean enabled;

    public FlightUpsellPortalService(FlightUpsellService upsellService, SearchResponseMapper responseMapper,
                                     @Value("${odeysys.flight.search.enabled:false}") boolean enabled) {
        this.upsellService = upsellService;
        this.responseMapper = responseMapper;
        this.enabled = enabled;
    }

    public UpsellingResponse upsell(PortalSessionUser user, UpsellingRequest request) {
        if (!enabled) {
            throw new LegacyErrorModelException(503, FlightSearchPortalService.MSG_DISABLED);
        }
        if (!FlightSearchPortalService.sellsFlights(user)) {
            throw new LegacyErrorModelException(401, FlightSearchPortalService.MSG_SESSION_EXPIRED);
        }
        String offerId = request == null || request.selectedOffer() == null || request.selectedOffer().offers() == null
                ? null : request.selectedOffer().offers().keySet().stream().findFirst().orElse(null);
        if (offerId == null) {
            throw new LegacyErrorModelException(409, MSG_NOT_AVAILABLE);
        }
        boolean baggageOnly = request.filters() != null && request.filters().isBaggageFareOnly();
        FlightUpsellService.Outcome outcome;
        try {
            outcome = upsellService.upsell(FlightSearchPortalService.searcher(user), offerId, baggageOnly);
        } catch (FlightUpsellService.OfferNotAvailableException e) {
            log.info("[FlightUpsellPortalService][upsell] agency={} not available: {}", user.getAgencyCode(),
                    e.getMessage());
            throw new LegacyErrorModelException(409, MSG_NOT_AVAILABLE);
        }
        if (!outcome.supported()) {
            return new UpsellingResponse(false, null);
        }
        return new UpsellingResponse(true, responseMapper.mapOffers(outcome.offers(), outcome.tripType(),
                user.getRoundUpStatus(), user.getActualDecimalCount()));
    }
}
