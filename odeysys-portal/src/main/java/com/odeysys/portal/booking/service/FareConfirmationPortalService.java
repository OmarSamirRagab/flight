package com.odeysys.portal.booking.service;

import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.offer.Money;
import com.odeysys.common.flight.offer.OffersResponse;
import com.odeysys.common.flight.service.FareConfirmationService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.FareConfirmationOffer;
import com.odeysys.portal.booking.dto.FareConfirmationRequest;
import com.odeysys.portal.booking.dto.FareConfirmationResponse;
import com.odeysys.portal.flight.service.FlightSearchPortalService;
import com.odeysys.portal.flight.service.FlightUpsellPortalService;
import com.odeysys.portal.flight.service.SearchResponseMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import java.util.UUID;

/**
 * {@code POST /v2/booking/fare-confirmation} and {@code DELETE /v2/booking/offer}: port of legacy
 * {@code FareConfirmAppPortalServiceImpl}. The old price is the stored offer's, the current price the confirmed
 * offer's, both with the agent's on-the-fly markup and rounded like legacy {@code FlightPricesUtil}; the price status
 * compares the rounded amounts ({@code FareStatus.fromComparison}).
 */
@Slf4j
@Service
public class FareConfirmationPortalService {

    static final String TYPE_NOT_AVAILABLE = "FC-001";
    static final String MSG_TOKEN_REQUIRED = "Flight token is required";
    static final int FARE_UP = 0;
    static final int FARE_DOWN = 1;
    static final int FARE_EQUAL = 2;

    private final FareConfirmationService confirmationService;
    private final SearchResponseMapper responseMapper;
    private final boolean enabled;

    public FareConfirmationPortalService(FareConfirmationService confirmationService,
                                         SearchResponseMapper responseMapper,
                                         @Value("${odeysys.flight.search.enabled:false}") boolean enabled) {
        this.confirmationService = confirmationService;
        this.responseMapper = responseMapper;
        this.enabled = enabled;
    }

    public FareConfirmationResponse confirm(PortalSessionUser user, FareConfirmationRequest request) {
        if (!enabled) {
            throw new LegacyErrorModelException(503, FlightSearchPortalService.MSG_DISABLED);
        }
        if (!FlightSearchPortalService.sellsFlights(user)) {
            throw new LegacyErrorModelException(401, FlightSearchPortalService.MSG_SESSION_EXPIRED);
        }
        String offerId = offerId(request);
        FareConfirmationService.Outcome outcome;
        try {
            outcome = confirmationService.confirm(FlightSearchPortalService.searcher(user), offerId,
                    agentMarkup(request.offers().get(offerId)));
        } catch (FareConfirmationService.OfferNotAvailableException e) {
            log.info("[FareConfirmationPortalService][confirm] agency={} not available: {}", user.getAgencyCode(),
                    e.getMessage());
            throw notAvailable();
        }

        TripType tripType = outcome.flight().tripType();
        BigDecimal agentMarkup = outcome.flight().agentMarkup();
        String currency = user.getAgencyCurrency();
        Money oldPrice = price(total(outcome.storedOffer(), agentMarkup), currency, tripType, user.getRoundUpStatus(),
                user.getActualDecimalCount());
        Money currentPrice = price(total(outcome.flight().offer(), agentMarkup), currency, tripType,
                user.getRoundUpStatus(), user.getActualDecimalCount());
        int fareStatus = fareStatus(oldPrice.amount(), currentPrice.amount());
        OffersResponse flight = fareStatus == FARE_EQUAL ? null
                : responseMapper.mapOffers(Map.of(UUID.randomUUID().toString(), outcome.flight().offer()), tripType,
                user.getRoundUpStatus(), user.getActualDecimalCount(), agentMarkup);
        return new FareConfirmationResponse(oldPrice, currentPrice, fareStatus, flight, null, outcome.token());
    }

    /** Legacy {@code removeTokenFromCache}: a blank token is a bad request, anything else answers 204. */
    public void release(PortalSessionUser user, String flightToken) {
        if (flightToken == null || flightToken.isBlank()) {
            throw LegacyApiException.badRequest(MSG_TOKEN_REQUIRED);
        }
        confirmationService.release(flightToken.trim(), user.getAgencyCode(), user.getUserId());
    }

    /** The one key of {@code offers}; none or several: the flight is not available. */
    static String offerId(FareConfirmationRequest request) {
        if (request == null || request.offers() == null || request.offers().size() != 1) {
            throw notAvailable();
        }
        String offerId = request.offers().keySet().iterator().next();
        if (offerId == null || offerId.isBlank()) {
            throw notAvailable();
        }
        return offerId;
    }

    /** Legacy {@code FlightResponseDtoToOptionMapper}: a negative on-the-fly markup counts as 0, none as 0. */
    static BigDecimal agentMarkup(FareConfirmationOffer offer) {
        if (offer == null || offer.priceDetails() == null || offer.priceDetails().onFlyMarkupAmount() == null
                || offer.priceDetails().onFlyMarkupAmount().amount() == null) {
            return BigDecimal.ZERO;
        }
        BigDecimal amount = offer.priceDetails().onFlyMarkupAmount().amount();
        return amount.signum() < 0 ? BigDecimal.ZERO : amount;
    }

    /**
     * Legacy {@code FlightPricesUtil.getUpdatedPrice}, in {@code double} like legacy: odeysysPrice + agency markup +
     * agent markup - discount (the supplier total when the offer was not priced).
     */
    static double total(FlightOffer offer, BigDecimal agentMarkup) {
        FlightOffer.Pricing pricing = offer.pricing();
        if (pricing == null) {
            return offer.price().total().doubleValue() + agentMarkup.doubleValue();
        }
        return pricing.sellingPrice().doubleValue() + pricing.agencyMarkup().doubleValue() + agentMarkup.doubleValue()
                - pricing.discount().doubleValue();
    }

    /**
     * Legacy {@code calculateTotalUpdatedPriceAsMoney}: one way and multi-city {@code createCeilingMoneyDto} (CEILING to
     * a whole unit when the agency rounds up, else to the decimal count); round trip {@code createMoneyDto} (CEILING to
     * a whole unit, else HALF_UP to the decimal count).
     */
    static Money price(double amount, String currency, TripType tripType, int roundUpStatus, int decimalCount) {
        BigDecimal value = BigDecimal.valueOf(amount);
        if (roundUpStatus == 0) {
            return new Money(value.setScale(0, RoundingMode.CEILING), currency);
        }
        RoundingMode mode = tripType == TripType.ROUND_TRIP ? RoundingMode.HALF_UP : RoundingMode.CEILING;
        return new Money(value.setScale(decimalCount, mode), currency);
    }

    /** Legacy {@code FareStatus.fromComparison(old, new)}: new above old is UP, below is DOWN. */
    static int fareStatus(BigDecimal oldAmount, BigDecimal newAmount) {
        double oldValue = oldAmount.doubleValue();
        double newValue = newAmount.doubleValue();
        if (newValue > oldValue) {
            return FARE_UP;
        }
        return newValue < oldValue ? FARE_DOWN : FARE_EQUAL;
    }

    private static LegacyErrorModelException notAvailable() {
        return new LegacyErrorModelException(409, FlightUpsellPortalService.MSG_NOT_AVAILABLE, TYPE_NOT_AVAILABLE);
    }
}
