package com.odeysys.common.flight.service;

import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.flight.client.AncillaryConnector.Ancillaries;
import com.odeysys.common.flight.client.AncillaryConnector.AncillaryPassenger;
import com.odeysys.common.flight.client.AncillaryConnector.Bag;
import com.odeysys.common.flight.client.AncillaryConnector.MealOffer;
import com.odeysys.common.flight.dto.ServiceQuote;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.PassengerInput;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.repository.FlightTokenStore;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Baggage and meals per passenger (port of legacy {@code ServiceQuoteAppServiceImpl.ssrServiceQuotePortalV2} and
 * {@code SpecialServiceOptionToFlightServiceQuoteMapper} for NDC integration suppliers). The supplier's new offer
 * identity, and whether it wants a fare check with the chosen extras, are kept with the flight.
 */
@Service
@RequiredArgsConstructor
public class AncillaryQuoteService {

    /** Legacy {@code Constants.FAILED_TO_RETRIEVE_ANCILLARIES}. */
    static final String MSG_FAILED = "Failed to retrieve ancillaries.";

    private final AddPaxService addPaxService;
    private final AncillaryCaller caller;
    private final FlightTokenStore tokenStore;
    private final QuoteSigner signer;

    /** @param passengers one per input passenger, in the same order */
    public record Quote(String offerId, String responseId, List<PassengerQuote> passengers) {
    }

    /** @param passengerRefId the supplier's passenger key, null when the supplier did not name the passenger */
    public record PassengerQuote(String passengerRefId, ServiceQuote quote) {
    }

    public Quote quote(FlightSearchService.Searcher searcher, String token, ConfirmedFlight flight,
                       List<PassengerInput> passengers, SelectedExtras extras) {
        addPaxService.checkTravelDocuments(flight.query(), passengers);
        String scope = QuoteSigner.scope(token, searcher.agencyCurrency());
        if (flight.flags() == null || !flight.flags().offerHasAncillary()) {
            // Legacy did not call the supplier: nothing sold.
            return new Quote(null, null, passengers.stream()
                    .map(p -> new PassengerQuote(null, quote(searcher, scope, null))).toList());
        }
        Ancillaries answer = caller.call(searcher, flight, SeatMapService.selectedBundles(extras),
                LegacyApiException::badRequest, MSG_FAILED,
                (connector, account, call) -> connector.ancillaries(account, call, flight.tripType()));
        if (!tokenStore.update(token, flight.withNewerIdentity(answer.offerId(), answer.responseId())
                .withFareCheckRequired(answer.fareCheckRequired()), searcher.agencyCode(), searcher.userId())) {
            throw ConfirmedFlightLoader.gone();
        }
        List<AncillaryPassenger> open = new ArrayList<>(answer.passengers());
        List<PassengerQuote> quotes = new ArrayList<>();
        for (PassengerInput passenger : passengers) {
            AncillaryPassenger match = open.stream().filter(p -> key(p).equals(key(passenger))).findFirst()
                    .orElse(null);
            // Two passengers of the same name get one entry each (legacy failed).
            open.remove(match);
            quotes.add(new PassengerQuote(match == null ? null : match.passengerRefId(),
                    quote(searcher, scope, match)));
        }
        return new Quote(answer.offerId(), answer.responseId(), quotes);
    }

    /** Legacy {@code buildRefName}: type and names, the only values legacy matched the supplier's passengers by. */
    private static String key(AncillaryPassenger p) {
        return key(p.type(), p.firstName(), p.middleName(), p.lastName());
    }

    private static String key(PassengerInput p) {
        String type = switch (p.passengerType() == null ? 0 : p.passengerType()) {
            case 1 -> "ADT";
            case 2 -> "CHD";
            case 3 -> "INF";
            default -> "NONE";
        };
        return key(type, p.firstName(), null, p.lastName());
    }

    private static String key(String type, String first, String middle, String last) {
        return (Objects.toString(type, "") + Objects.toString(first, "").trim() + Objects.toString(middle, "").trim()
                + Objects.toString(last, "").trim()).toLowerCase(Locale.ROOT);
    }

    private ServiceQuote quote(FlightSearchService.Searcher searcher, String scope, AncillaryPassenger p) {
        long expiresAt = signer.expiresAt();
        int decimals = searcher.decimalCount();
        ServiceQuote.Ancillaries ancillaries = new ServiceQuote.Ancillaries(
                routes(scope, p == null ? List.of() : p.onwardMeals(), expiresAt),
                routes(scope, p == null ? List.of() : p.returnMeals(), expiresAt));
        ServiceQuote.Baggage baggage = new ServiceQuote.Baggage(
                bags(scope, p == null ? List.of() : p.onwardBags(), expiresAt, decimals),
                bags(scope, p == null ? List.of() : p.returnBags(), expiresAt, decimals));
        return new ServiceQuote(new ServiceQuote.Data(ancillaries, baggage, null, null, null),
                searcher.agencyCurrency());
    }

    /** The meals grouped by segment route, in the supplier's order. */
    private List<ServiceQuote.Route> routes(String scope, List<MealOffer> meals, long expiresAt) {
        Map<String, List<ServiceQuote.MealOption>> byRoute = new LinkedHashMap<>();
        for (MealOffer meal : meals) {
            byRoute.computeIfAbsent(meal.origin() + "/" + meal.destination(), route -> new ArrayList<>())
                    .add(new ServiceQuote.MealOption(meal.name(), meal.description(),
                            Double.parseDouble(meal.amount()), meal.code(), null,
                            mealMeta(scope, meal, expiresAt)));
        }
        return byRoute.entrySet().stream().map(entry -> new ServiceQuote.Route(entry.getKey(), null,
                new ServiceQuote.Meal(entry.getValue()))).toList();
    }

    private ServiceQuote.MealMeta mealMeta(String scope, MealOffer m, long expiresAt) {
        ServiceQuote.MealMeta unsigned = mealMeta(m, expiresAt, null);
        return mealMeta(m, expiresAt, QuoteSignatures.sign(signer, scope, unsigned));
    }

    private static ServiceQuote.MealMeta mealMeta(MealOffer m, long expiresAt, String signature) {
        return new ServiceQuote.MealMeta(m.code(), m.description(), m.amount(), m.name(), m.available(), null, null,
                null, null, null, m.flightNumber(), m.arrival(), m.departure(), m.origin() + "/" + m.destination(),
                m.journeyCode(), null, m.arrivalTerminal(), m.origin(), m.destination(), m.departureTerminal(),
                m.actualAmount(), m.flightId(), expiresAt, signature);
    }

    private ServiceQuote.BaggageDirection bags(String scope, List<Bag> bags, long expiresAt, int decimals) {
        return new ServiceQuote.BaggageDirection(bags.stream().map(bag -> {
            ServiceQuote.BaggageMeta unsigned = bagMeta(bag, expiresAt, null);
            return new ServiceQuote.BaggageOption(bag.description(),
                    new BigDecimal(bag.amount()).setScale(decimals, RoundingMode.HALF_UP).doubleValue(),
                    bagMeta(bag, expiresAt, QuoteSignatures.sign(signer, scope, unsigned)));
        }).toList());
    }

    private static ServiceQuote.BaggageMeta bagMeta(Bag b, long expiresAt, String signature) {
        return new ServiceQuote.BaggageMeta(null, 0, null, b.amount(), false, null, null, null, b.name(), b.code(),
                b.description(), b.actualAmount(), null, null, null, null, b.available(), 0, b.origin(),
                b.destination(), b.perSegment(), b.flightId(), expiresAt, signature);
    }
}
