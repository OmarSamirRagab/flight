package com.odeysys.common.flight.service;

import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.dto.ServiceQuote;
import com.odeysys.common.flight.dto.ServiceQuote.BaggageMeta;
import com.odeysys.common.flight.dto.ServiceQuote.BundleMeta;
import com.odeysys.common.flight.dto.ServiceQuote.MealMeta;
import com.odeysys.common.flight.dto.ServiceQuote.SelectedSeat;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.model.SelectedExtras.PassengerExtras;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Reads the extras the browser sends back with the passengers and checks their signatures (port of legacy
 * {@code FlightServiceQuoteToSpecialServiceOptionMapper}). A changed, expired or foreign option is 400
 * {@code ErrorModel}, as legacy. Different from legacy: on one-way and round trips every chosen bag counts, legacy
 * dropped all but the first one of a direction (bags sold per segment were lost).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SelectedExtrasService {

    /** Legacy {@code Constants.MSG_ERROR_INVALID_REQUEST}. */
    static final String MSG_INVALID_REQUEST =
            "Unable to process your request. Please refresh the page and try again.";
    static final String MSG_CHECK_AGAIN =
            "The price of the selected extra services must be checked again before booking. Please try again.";

    private final QuoteSigner signer;
    private final JsonMapper jsonMapper;

    /**
     * @param passengerType 1 adult, 2 child, 3 infant
     * @param quote         the JSON of {@code flightServiceQuote} ({@link ServiceQuote}), or null
     */
    public record PassengerQuote(Integer passengerType, boolean leadPassenger, String passengerRefId, Object quote) {
    }

    /**
     * @param currency the currency of the confirmed flight; a quote in another one is refused
     */
    public SelectedExtras select(String flightToken, String currency, List<PassengerQuote> passengers) {
        String scope = QuoteSigner.scope(flightToken, currency);
        SelectedExtras extras = new SelectedExtras(passengers.stream().map(p -> passenger(scope, currency, p))
                .toList());
        checkConsistent(extras);
        return extras;
    }

    /**
     * The extras to charge, save and send for a booking. When the supplier asked for a fare check, these are the ones
     * it confirmed in the last recheck, at its prices; without a recheck of this very choice the booking is refused.
     */
    public SelectedExtras forBooking(String flightToken, ConfirmedFlight flight, List<PassengerQuote> passengers) {
        SelectedExtras extras = select(flightToken, flight.offer().price().currency(), passengers);
        if (!extras.hasAncillaries()) {
            return extras;
        }
        requirePassengerKeys(extras);
        if (!flight.fareCheckRequired()) {
            return extras;
        }
        if (!extras.sameSelection(flight.checkedExtras())) {
            log.warn("[SelectedExtrasService][forBooking] the chosen extras were not checked with the supplier");
            throw LegacyApiException.conflict(MSG_CHECK_AGAIN);
        }
        return flight.checkedExtras();
    }

    /** The supplier gets baggage, meals and seats by its passenger key: without it they would be lost. */
    static void requirePassengerKeys(SelectedExtras extras) {
        Set<String> keys = new HashSet<>();
        for (PassengerExtras p : extras.passengers()) {
            if (p.hasOwn() && (p.passengerRefId() == null || p.passengerRefId().isBlank()
                    || !keys.add(p.passengerRefId()))) {
                log.warn("[SelectedExtrasService][requirePassengerKeys] extras of a passenger without his own key");
                throw invalid();
            }
        }
    }

    /**
     * Choices that could not be charged, saved and sent alike: an infant's own extras, other bundles than the lead
     * passenger's, two bundles for a journey, two seats for a segment.
     */
    private static void checkConsistent(SelectedExtras extras) {
        List<String> party = bundleKeys(extras.bundles());
        boolean consistent = unique(extras.bundles().stream().map(BundleMeta::flightId).toList());
        for (PassengerExtras p : extras.passengers()) {
            consistent = consistent && !(p.type() == PaxType.INF && p.hasOwn())
                    && (p.bundles().isEmpty() || bundleKeys(p.bundles()).equals(party))
                    && unique(p.seats().stream().map(SelectedSeat::segmentCode).toList());
        }
        if (!consistent) {
            log.warn("[SelectedExtrasService][checkConsistent] the chosen extras contradict each other");
            throw invalid();
        }
    }

    private static List<String> bundleKeys(List<BundleMeta> bundles) {
        return bundles.stream().map(b -> b.flightId() + "|" + b.bundleCode()).sorted().toList();
    }

    private static boolean unique(List<String> values) {
        return new HashSet<>(values).size() == values.size();
    }

    /** A bag or meal at a new price, for the browser to replace the chosen one's (legacy {@code FareCheckAncillaries}). */
    public record RepricedExtra(String route, String ancillaryCode, String ancillaryType, String amount,
                                double actualAmount, long expiresAt, String signature) {
    }

    /** Legacy {@code PassengerFareCheckAncillariesDto}. */
    public record RepricedPassenger(String passengerRefId, List<RepricedExtra> ancillaries) {
    }

    /** Every passenger's bags and meals, signed again. Seats are not in the legacy answer. */
    public List<RepricedPassenger> repriced(String flightToken, String currency, SelectedExtras extras) {
        String scope = QuoteSigner.scope(flightToken, currency);
        long expiresAt = signer.expiresAt();
        List<RepricedPassenger> result = new ArrayList<>();
        for (PassengerExtras p : extras.passengers()) {
            List<RepricedExtra> items = new ArrayList<>();
            p.baggage().forEach(bag -> items.add(new RepricedExtra(bag.origin() + "/" + bag.destination(),
                    bag.ssrCode(), "Baggage", bag.amount(), bag.actualAmount(), expiresAt,
                    QuoteSignatures.sign(signer, scope, bag.withExpiry(expiresAt)))));
            p.meals().forEach(meal -> items.add(new RepricedExtra(meal.segmentCode(), meal.mealCode(), "Meal",
                    meal.mealCharge(), meal.actualMealCharge(), expiresAt,
                    QuoteSignatures.sign(signer, scope, meal.withExpiry(expiresAt)))));
            if (!items.isEmpty()) {
                result.add(new RepricedPassenger(p.passengerRefId(), items));
            }
        }
        return result;
    }

    private PassengerExtras passenger(String scope, String currency, PassengerQuote passenger) {
        PaxType type = switch (passenger.passengerType() == null ? 1 : passenger.passengerType()) {
            case 2 -> PaxType.CHD;
            case 3 -> PaxType.INF;
            default -> PaxType.ADT;
        };
        ServiceQuote.Data data = data(passenger.quote(), currency);
        ServiceQuote.Bundles bundles = data.bundles() == null ? new ServiceQuote.Bundles(null, null) : data.bundles();
        ServiceQuote.Baggage baggage = data.baggage() == null ? new ServiceQuote.Baggage(null, null) : data.baggage();
        ServiceQuote.Ancillaries ancillaries = data.ancillaries() == null
                ? new ServiceQuote.Ancillaries(null, null) : data.ancillaries();

        List<BundleMeta> bundleList = Stream.concat(each(bundles.onwardJourney()), each(bundles.returnJourney()))
                .flatMap(direction -> each(direction.options())).map(ServiceQuote.BundleOption::bundleMetaData)
                .toList();
        List<BaggageMeta> bags = Stream.of(baggage.onwardJourney(), baggage.returnJourney())
                .filter(Objects::nonNull).flatMap(direction -> each(direction.options()))
                .map(ServiceQuote.BaggageOption::baggageMetaData).toList();
        List<MealMeta> meals = Stream.concat(each(ancillaries.onwardRoutes()), each(ancillaries.returnRoutes()))
                .map(ServiceQuote.Route::meal).filter(Objects::nonNull).flatMap(meal -> each(meal.options()))
                .map(ServiceQuote.MealOption::mealMetaData).toList();
        // NDC seats are in the selected-seats lists; one sent the old way would be dropped without a word.
        if (Stream.concat(each(ancillaries.onwardRoutes()), each(ancillaries.returnRoutes())).map(ServiceQuote.Route::seat)
                .anyMatch(seat -> seat != null && jsonMapper.writeValueAsString(seat).contains("\"seatNumber\""))) {
            log.warn("[SelectedExtrasService][passenger] a seat that is not from the seat map");
            throw invalid();
        }
        List<SelectedSeat> seats = new ArrayList<>(
                Stream.concat(each(data.onwardSelectedSeats()), each(data.returnSelectedSeats())).toList());

        check(bundleList, "bundle", m -> QuoteSignatures.valid(signer, scope, m));
        check(bags, "baggage", m -> QuoteSignatures.valid(signer, scope, m));
        check(meals, "meal", m -> QuoteSignatures.valid(signer, scope, m));
        check(seats, "seat", s -> QuoteSignatures.valid(signer, scope, s));
        return new PassengerExtras(passenger.passengerRefId(), type, passenger.leadPassenger(), bundleList, bags,
                meals, seats);
    }

    private ServiceQuote.Data data(Object quote, String currency) {
        ServiceQuote parsed;
        try {
            parsed = quote == null ? null : jsonMapper.convertValue(quote, ServiceQuote.class);
        } catch (JacksonException | IllegalArgumentException e) {
            log.warn("[SelectedExtrasService][data] unreadable extras: {}", e.getMessage());
            throw invalid();
        }
        if (parsed != null && parsed.currency() != null && !parsed.currency().isBlank()
                && !parsed.currency().equalsIgnoreCase(currency)) {
            log.warn("[SelectedExtrasService][data] extras in {} for a flight in {}", parsed.currency(), currency);
            throw invalid();
        }
        return parsed == null || parsed.flightServiceQuote() == null
                ? new ServiceQuote.Data(null, null, null, null, null) : parsed.flightServiceQuote();
    }

    private static <T> void check(List<T> options, String kind, Function<T, Boolean> valid) {
        for (T option : options) {
            // An option without its signed part was chosen too: never go on without it.
            if (option == null || !valid.apply(option)) {
                log.warn("[SelectedExtrasService][check] changed, expired or foreign {} option", kind);
                throw invalid();
            }
        }
    }

    private static LegacyErrorModelException invalid() {
        return new LegacyErrorModelException(400, MSG_INVALID_REQUEST);
    }

    private static <T> Stream<T> each(List<T> list) {
        return list == null ? Stream.empty() : list.stream().filter(Objects::nonNull);
    }
}
