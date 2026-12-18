package com.odeysys.portal.booking.service;

import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.offer.Money;
import com.odeysys.common.flight.offer.OffersResponse;
import com.odeysys.common.flight.service.FareRecheckService;
import com.odeysys.common.flight.service.SelectedExtrasService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.FareRecheckRequest;
import com.odeysys.portal.booking.dto.FareRecheckResponse;
import com.odeysys.portal.flight.service.FlightSearchPortalService;
import com.odeysys.portal.flight.service.SearchResponseMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/**
 * {@code POST /v2/booking/fare-recheck-book} and {@code fare-recheck-hold}: port of legacy
 * {@code FareRecheckAppService.fareReCheckPaymentConfirmation}. The old price is the stored offer's before the recheck,
 * the current price the re-priced offer's, both with the agent's on-the-fly markup and the selected extras, rounded
 * like legacy {@code FlightPricesUtil.calculateTotalUpdatedPriceAsMoneyWithSSR}; the price status compares the rounded
 * amounts. The extras in {@code flightServiceQuote} count only with the signature the server gave them.
 */
@Service
@RequiredArgsConstructor
public class FareRecheckPortalService {

    private final PassengerDetailsPortalService passengerDetails;
    private final FareRecheckService recheckService;
    private final SelectedExtrasService selectedExtrasService;
    private final SearchResponseMapper responseMapper;

    public FareRecheckResponse recheck(PortalSessionUser user, String flightToken, FareRecheckRequest request,
                                       FareRecheckService.Mode mode) {
        ConfirmedFlight flight = passengerDetails.load(user, flightToken);
        if (request == null || request.passengers() == null) {
            throw AddPaxPortalService.passengersRequired();
        }
        // Validated as add-pax does (malformed dates are a 400); legacy did not store them here either.
        AddPaxPortalService.toInputs(request.passengers());

        SelectedExtras extras = selectedExtrasService.select(flightToken.trim(), flight.offer().price().currency(),
                AncillaryPortalService.quotes(request.passengers()));
        FareRecheckService.Outcome outcome = recheckService.recheck(FlightSearchPortalService.searcher(user),
                flightToken.trim(), flight, extras, mode);
        TripType tripType = flight.tripType();
        BigDecimal agentMarkup = flight.agentMarkup() == null ? BigDecimal.ZERO : flight.agentMarkup();
        Money oldPrice = price(outcome.before().offer(), agentMarkup, extras.total(flight.query()).doubleValue(),
                user, tripType);
        Money currentPrice = price(outcome.after().offer(), agentMarkup,
                outcome.extras().total(flight.query()).doubleValue(), user, tripType);
        int fareStatus = FareConfirmationPortalService.fareStatus(oldPrice.amount(), currentPrice.amount());
        OffersResponse offers = fareStatus == FareConfirmationPortalService.FARE_EQUAL ? null
                : responseMapper.mapOffers(Map.of(UUID.randomUUID().toString(), outcome.after().offer()), tripType,
                user.getRoundUpStatus(), user.getActualDecimalCount(), agentMarkup);
        return new FareRecheckResponse(oldPrice, currentPrice, fareStatus, offers, outcome.supplierRepriced()
                ? selectedExtrasService.repriced(flightToken.trim(), user.getAgencyCurrency(), outcome.extras()) : null);
    }

    private static Money price(FlightOffer offer, BigDecimal agentMarkup, double extras, PortalSessionUser user,
                               TripType tripType) {
        return priceWithExtras(FareConfirmationPortalService.total(offer, agentMarkup), extras, user.getAgencyCurrency(),
                tripType, user.getRoundUpStatus(), user.getActualDecimalCount());
    }

    /**
     * Legacy {@code calculateTotalUpdatedPriceAsMoneyWithSSR}: the fare rounded per trip type as if the agency did not
     * round up (fare confirmation's rounding with {@code roundUpStatus} 1), plus the extras, then {@code ceilingPrice}
     * with the agency's {@code roundUpStatus} (the same as fare confirmation's one-way rounding).
     */
    static Money priceWithExtras(double total, double extras, String currency, TripType tripType, int roundUpStatus,
                                 int decimalCount) {
        Money fare = FareConfirmationPortalService.price(total, currency, tripType, 1, decimalCount);
        return FareConfirmationPortalService.price(fare.amount().doubleValue() + extras, currency, TripType.ONE_WAY,
                roundUpStatus, decimalCount);
    }
}
