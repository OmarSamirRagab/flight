package com.odeysys.portal.booking.service;

import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.service.OfferFareRuleService;
import com.odeysys.common.flight.service.PaxFareRuleService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.FareConfirmationRequest;
import com.odeysys.portal.booking.dto.FareRuleCheckResponse;
import com.odeysys.portal.booking.dto.LccFareRule;
import com.odeysys.portal.flight.service.FlightSearchPortalService;
import com.odeysys.portal.flight.service.FlightUpsellPortalService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.function.Supplier;

/** The fare-rule calls outside the passenger page: port of the legacy {@code BookingControllerV2} methods. */
@Slf4j
@Service
public class FareRulePortalService {

    /** Legacy {@code Constants.ERROR_FULL_FARE_RULE_NOT_SUPPORTED}. */
    static final String MSG_NOT_SUPPORTED = "Supplier Does not Support Full Fare Rule";

    private final PassengerDetailsPortalService passengerDetails;
    private final PaxFareRuleService paxFareRules;
    private final OfferFareRuleService offerFareRules;
    private final boolean enabled;

    public FareRulePortalService(PassengerDetailsPortalService passengerDetails, PaxFareRuleService paxFareRules,
                                 OfferFareRuleService offerFareRules,
                                 @Value("${odeysys.flight.search.enabled:false}") boolean enabled) {
        this.passengerDetails = passengerDetails;
        this.paxFareRules = paxFareRules;
        this.offerFareRules = offerFareRules;
        this.enabled = enabled;
    }

    /** {@code GET /v2/booking/fare-rule-check} (header {@code token}). */
    public FareRuleCheckResponse fareRules(PortalSessionUser user, String token) {
        ConfirmedFlight flight = passengerDetails.load(user, token);
        if (!paxFareRules.fullFareRulesAllowed(flight.offer().supplierName())) {
            throw LegacyApiException.conflict(MSG_NOT_SUPPORTED);
        }
        return PassengerDetailsPortalService.response(paxFareRules.fareRules(flight));
    }

    /** {@code POST /v2/booking/fare-rule-check-search}. */
    public FareRuleCheckResponse searchFareRules(PortalSessionUser user, FareConfirmationRequest request) {
        return withOffer(user, () -> PassengerDetailsPortalService.response(
                offerFareRules.fullRules(user.getAgencyCode(), FareConfirmationPortalService.offerId(request))));
    }

    /** {@code POST /v2/booking/LCC-fare-rule}. */
    public List<LccFareRule> lccFareRules(PortalSessionUser user, FareConfirmationRequest request) {
        return withOffer(user, () -> offerFareRules.chargeRules(FlightSearchPortalService.searcher(user),
                        FareConfirmationPortalService.offerId(request)).stream()
                .map(rule -> new LccFareRule(rule.name(), rule.description())).toList());
    }

    private <T> T withOffer(PortalSessionUser user, Supplier<T> call) {
        if (!enabled) {
            throw new LegacyErrorModelException(503, FlightSearchPortalService.MSG_DISABLED);
        }
        if (!FlightSearchPortalService.sellsFlights(user)) {
            throw new LegacyErrorModelException(401, FlightSearchPortalService.MSG_SESSION_EXPIRED);
        }
        try {
            return call.get();
        } catch (OfferFareRuleService.OfferNotFoundException e) {
            log.info("[FareRulePortalService][withOffer] agency={} {}", user.getAgencyCode(), e.getMessage());
            throw new LegacyErrorModelException(409, FlightUpsellPortalService.MSG_NOT_AVAILABLE,
                    FareConfirmationPortalService.TYPE_NOT_AVAILABLE);
        }
    }
}
