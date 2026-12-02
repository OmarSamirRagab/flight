package com.odeysys.common.flight.search;

import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.TripType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Port of legacy {@code SearchAppPortalServiceImpl.filterByFlightNumber}: GDS offers with the same flight numbers
 * are reduced to the cheapest, LCC offers are all kept, round trips mixing LCC and GDS are dropped, and the result is
 * sorted by price.
 */
public final class SearchResultFilter {

    private SearchResultFilter() {
    }

    public static List<FlightOffer> apply(List<FlightOffer> offers, TripType tripType) {
        Map<String, FlightOffer> cheapestGds = new LinkedHashMap<>();
        List<FlightOffer> lcc = new ArrayList<>();
        for (FlightOffer offer : offers) {
            // Legacy response mapping skipped these: no price, or a connection leaving before the previous arrival.
            if (offer.price().total().signum() <= 0 || !connectionsValid(offer)) {
                continue;
            }
            if (offer.lcc()) {
                lcc.add(offer);
                continue;
            }
            cheapestGds.merge(routeKey(offer, tripType), offer,
                    (existing, incoming) -> incoming.price().total().compareTo(existing.price().total()) < 0
                            ? incoming : existing);
        }
        List<FlightOffer> result = new ArrayList<>(cheapestGds.values());
        result.addAll(lcc);
        result.sort(Comparator.comparing(offer -> offer.price().total()));
        return result;
    }

    /** Legacy {@code FlightLegConnectionValidator}: within a journey no segment departs before the previous lands. */
    static boolean connectionsValid(FlightOffer offer) {
        for (FlightOffer.Journey journey : offer.journeys()) {
            List<FlightOffer.Segment> segments = journey.segments();
            for (int i = 1; i < segments.size(); i++) {
                if (segments.get(i).departure().isBefore(segments.get(i - 1).arrival())) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Flight numbers joined by {@code -}; round trip: onward and return joined by {@code _}. */
    private static String routeKey(FlightOffer offer, TripType tripType) {
        List<String> perJourney = offer.journeys().stream()
                .map(journey -> journey.segments().stream()
                        .map(FlightOffer.Segment::marketingFlightNumber)
                        .filter(number -> number != null && !number.isEmpty())
                        .collect(Collectors.joining("-")))
                .toList();
        if (tripType == TripType.ROUND_TRIP) {
            return String.join("_", perJourney);
        }
        return perJourney.stream().filter(Objects::nonNull).filter(key -> !key.isEmpty())
                .collect(Collectors.joining("-"));
    }
}
