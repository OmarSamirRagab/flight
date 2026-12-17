package com.odeysys.common.flight.service;

import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.dto.ServiceQuote;
import com.odeysys.common.flight.dto.ServiceQuote.BaggageMeta;
import com.odeysys.common.flight.dto.ServiceQuote.BundleMeta;
import com.odeysys.common.flight.dto.ServiceQuote.MealMeta;
import com.odeysys.common.flight.dto.ServiceQuote.SelectedSeat;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.model.SelectedExtras.PassengerExtras;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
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

    private final QuoteSigner signer;
    private final JsonMapper jsonMapper;

    /**
     * @param passengerType 1 adult, 2 child, 3 infant
     * @param quote         the JSON of {@code flightServiceQuote} ({@link ServiceQuote}), or null
     */
    public record PassengerQuote(Integer passengerType, boolean leadPassenger, String passengerRefId, Object quote) {
    }

    public SelectedExtras select(String flightToken, List<PassengerQuote> passengers) {
        return new SelectedExtras(passengers.stream().map(p -> passenger(flightToken, p)).toList());
    }

    /** A bag or meal at a new price, for the browser to replace the chosen one's (legacy {@code FareCheckAncillaries}). */
    public record RepricedExtra(String route, String ancillaryCode, String ancillaryType, String amount,
                                double actualAmount, long expiresAt, String signature) {
    }

    /** Legacy {@code PassengerFareCheckAncillariesDto}. */
    public record RepricedPassenger(String passengerRefId, List<RepricedExtra> ancillaries) {
    }

    /** Every passenger's bags and meals, signed again. Seats are not in the legacy answer. */
    public List<RepricedPassenger> repriced(String flightToken, SelectedExtras extras) {
        long expiresAt = signer.expiresAt();
        List<RepricedPassenger> result = new ArrayList<>();
        for (PassengerExtras p : extras.passengers()) {
            List<RepricedExtra> items = new ArrayList<>();
            p.baggage().forEach(bag -> items.add(new RepricedExtra(bag.origin() + "/" + bag.destination(),
                    bag.ssrCode(), "Baggage", bag.amount(), bag.actualAmount(), expiresAt,
                    QuoteSignatures.sign(signer, flightToken, bag.withExpiry(expiresAt)))));
            p.meals().forEach(meal -> items.add(new RepricedExtra(meal.segmentCode(), meal.mealCode(), "Meal",
                    meal.mealCharge(), meal.actualMealCharge(), expiresAt,
                    QuoteSignatures.sign(signer, flightToken, meal.withExpiry(expiresAt)))));
            if (!items.isEmpty()) {
                result.add(new RepricedPassenger(p.passengerRefId(), items));
            }
        }
        return result;
    }

    private PassengerExtras passenger(String token, PassengerQuote passenger) {
        PaxType type = switch (passenger.passengerType() == null ? 1 : passenger.passengerType()) {
            case 2 -> PaxType.CHD;
            case 3 -> PaxType.INF;
            default -> PaxType.ADT;
        };
        ServiceQuote.Data data = data(passenger.quote());
        ServiceQuote.Bundles bundles = data.bundles() == null ? new ServiceQuote.Bundles(null, null) : data.bundles();
        ServiceQuote.Baggage baggage = data.baggage() == null ? new ServiceQuote.Baggage(null, null) : data.baggage();
        ServiceQuote.Ancillaries ancillaries = data.ancillaries() == null
                ? new ServiceQuote.Ancillaries(null, null) : data.ancillaries();

        List<BundleMeta> bundleList = Stream.concat(each(bundles.onwardJourney()), each(bundles.returnJourney()))
                .flatMap(direction -> each(direction.options())).map(ServiceQuote.BundleOption::bundleMetaData)
                .filter(Objects::nonNull).toList();
        List<BaggageMeta> bags = Stream.of(baggage.onwardJourney(), baggage.returnJourney())
                .filter(Objects::nonNull).flatMap(direction -> each(direction.options()))
                .map(ServiceQuote.BaggageOption::baggageMetaData).filter(Objects::nonNull).toList();
        List<MealMeta> meals = Stream.concat(each(ancillaries.onwardRoutes()), each(ancillaries.returnRoutes()))
                .map(ServiceQuote.Route::meal).filter(Objects::nonNull).flatMap(meal -> each(meal.options()))
                .map(ServiceQuote.MealOption::mealMetaData).filter(Objects::nonNull).toList();
        List<SelectedSeat> seats = new ArrayList<>(
                Stream.concat(each(data.onwardSelectedSeats()), each(data.returnSelectedSeats())).toList());

        check(bundleList, "bundle", m -> QuoteSignatures.valid(signer, token, m));
        check(bags, "baggage", m -> QuoteSignatures.valid(signer, token, m));
        check(meals, "meal", m -> QuoteSignatures.valid(signer, token, m));
        check(seats, "seat", s -> QuoteSignatures.valid(signer, token, s));
        return new PassengerExtras(passenger.passengerRefId(), type, passenger.leadPassenger(), bundleList, bags,
                meals, seats);
    }

    private ServiceQuote.Data data(Object quote) {
        ServiceQuote parsed;
        try {
            parsed = quote == null ? null : jsonMapper.convertValue(quote, ServiceQuote.class);
        } catch (JacksonException | IllegalArgumentException e) {
            log.warn("[SelectedExtrasService][data] unreadable extras: {}", e.getMessage());
            throw invalid();
        }
        return parsed == null || parsed.flightServiceQuote() == null
                ? new ServiceQuote.Data(null, null, null, null, null) : parsed.flightServiceQuote();
    }

    private static <T> void check(List<T> options, String kind, Function<T, Boolean> valid) {
        for (T option : options) {
            if (!valid.apply(option)) {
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
