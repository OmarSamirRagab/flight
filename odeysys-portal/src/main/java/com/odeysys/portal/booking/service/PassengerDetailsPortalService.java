package com.odeysys.portal.booking.service;

import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.PassengerDetails;
import com.odeysys.common.flight.model.SegmentFareRules;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.offer.Money;
import com.odeysys.common.flight.offer.OffersResponse;
import com.odeysys.common.flight.service.ConfirmedFlightLoader;
import com.odeysys.common.flight.service.PassengerDetailsService;
import com.odeysys.common.flight.service.PaxFareRuleService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.FareRule;
import com.odeysys.portal.booking.dto.FareRuleCheckResponse;
import com.odeysys.portal.booking.dto.PaxDetailsResponse;
import com.odeysys.portal.booking.dto.SegmentFareRule;
import com.odeysys.portal.financial.service.FinancialService;
import com.odeysys.portal.flight.service.FlightSearchPortalService;
import com.odeysys.portal.flight.service.SearchResponseMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The passenger page of a confirmed flight (header {@code FlightToken}): port of legacy {@code BookingControllerV2}
 * {@code pax-details} and {@code fare-rule-check-pax}. Every call loads the flight owner-checked.
 */
@Service
public class PassengerDetailsPortalService {

    /** Legacy {@code Constants.MSG_ERROR_INVALID_PARAMS} of {@code BookingUtils.getFlightToken}. */
    static final String MSG_INVALID_PARAMS = "One or more parameters are invalid or missing.";

    private final ConfirmedFlightLoader flightLoader;
    private final PaxFareRuleService fareRuleService;
    private final PassengerDetailsService detailsService;
    private final FinancialService financialService;
    private final SearchResponseMapper responseMapper;
    private final boolean enabled;
    private final double surcharge;

    public PassengerDetailsPortalService(ConfirmedFlightLoader flightLoader, PaxFareRuleService fareRuleService,
                                         PassengerDetailsService detailsService, FinancialService financialService,
                                         SearchResponseMapper responseMapper,
                                         @Value("${odeysys.flight.search.enabled:false}") boolean enabled,
                                         @Value("${odeysys.portal.payment.surcharge:0}") double surcharge) {
        this.flightLoader = flightLoader;
        this.fareRuleService = fareRuleService;
        this.detailsService = detailsService;
        this.financialService = financialService;
        this.responseMapper = responseMapper;
        this.enabled = enabled;
        this.surcharge = surcharge;
    }

    /** {@code GET /v2/booking/fare-rule-check-pax}. */
    public FareRuleCheckResponse fareRules(PortalSessionUser user, String flightToken) {
        return response(fareRuleService.fareRules(load(user, flightToken)));
    }

    static FareRuleCheckResponse response(Optional<List<SegmentFareRules>> rules) {
        return new FareRuleCheckResponse(rules
                .map(segments -> segments.stream().map(PassengerDetailsPortalService::segment).toList())
                .orElse(null));
    }

    /**
     * {@code GET /v2/booking/pax-details}. {@code surchargepayment} is the configured gateway surcharge (legacy message
     * {@code payment.surcharge}, the same value the payment methods show) and the UCCF fields are "no UCCF" (false, 0):
     * the legacy per-agency surcharge table lookup and UCCF calculation are not ported, the frontend reads neither.
     */
    public PaxDetailsResponse paxDetails(PortalSessionUser user, String flightToken) {
        ConfirmedFlight flight = load(user, flightToken);
        // Legacy asked for the payment methods first; their failure answers 404 as on the payment-methods endpoint.
        boolean paymentMethods = !financialService.paymentMethods(user, false).isEmpty();
        PassengerDetails details = detailsService.details(flight, new PassengerDetailsService.Agent(
                user.getAgencyCode(), user.getBranchCode(), user.getAgentId(), user.getBranchId(),
                user.getBookingFrom(), user.getEmail(), user.getPhoneNumber(), paymentMethods));
        OffersResponse offers = responseMapper.mapOffers(Map.of(UUID.randomUUID().toString(), flight.offer()),
                flight.tripType(), user.getRoundUpStatus(), user.getActualDecimalCount(), flight.agentMarkup());
        return new PaxDetailsResponse(offers, surcharge, 0.0, totalAfterOnFlyMarkup(flight, user), true,
                details.iqamaAllowed(), false, true, details.paxEmailEntryAllowed(), details.documentAllowed(),
                details.ssrAllowed(), details.ssrRequired(), details.bundleAllowed(), details.bundleRequired(),
                details.bookAndHoldAllowed(), details.directBookAllowed(), details.seatAllowed(),
                details.seatRequired(), details.addPaxAllowed(), details.defaultEmail(), details.defaultPhone(),
                details.defaultPhoneCode(), null, details.supplierValidation(), false, details.ndcIntegration());
    }

    /**
     * Legacy {@code applyOnFlyMarkup}: the updated price ({@code FlightPricesUtil.getUpdatedPrice}) without the agency
     * and agent markups when the session has an {@code agentId} (every agency agent), with them otherwise; rounded
     * with {@code createMoneyDto} for every trip type.
     */
    static Money totalAfterOnFlyMarkup(ConfirmedFlight flight, PortalSessionUser user) {
        BigDecimal agentMarkup = flight.agentMarkup() == null ? BigDecimal.ZERO : flight.agentMarkup();
        double total = FareConfirmationPortalService.total(flight.offer(), agentMarkup);
        if (user.getAgentId() != null) {
            FlightOffer.Pricing pricing = flight.offer().pricing();
            total = total - agentMarkup.doubleValue() - (pricing == null ? 0 : pricing.agencyMarkup().doubleValue());
        }
        return FareConfirmationPortalService.price(total, user.getAgencyCurrency(), TripType.ROUND_TRIP,
                user.getRoundUpStatus(), user.getActualDecimalCount());
    }

    /** Switch, session product and token checks shared by the passenger steps, then the owner-checked flight. */
    public ConfirmedFlight load(PortalSessionUser user, String flightToken) {
        if (!enabled) {
            throw new LegacyErrorModelException(503, FlightSearchPortalService.MSG_DISABLED);
        }
        if (!FlightSearchPortalService.sellsFlights(user)) {
            throw new LegacyErrorModelException(401, FlightSearchPortalService.MSG_SESSION_EXPIRED);
        }
        if (flightToken == null || flightToken.isBlank()) {
            // Legacy CBadRequestException: ErrorModel 400.
            throw new LegacyErrorModelException(400, MSG_INVALID_PARAMS);
        }
        return flightLoader.load(flightToken.trim(), user.getAgencyCode(), user.getUserId());
    }

    private static SegmentFareRule segment(SegmentFareRules segment) {
        return new SegmentFareRule(segment.origin(), segment.destination(), rules(segment.adultRules()),
                rules(segment.childRules()), rules(segment.infantRules()));
    }

    private static List<FareRule> rules(List<SegmentFareRules.Rule> rules) {
        return rules == null ? null : rules.stream()
                .map(rule -> new FareRule(rule.heading(), rule.ruleDescription(), rule.penalityList())).toList();
    }
}
