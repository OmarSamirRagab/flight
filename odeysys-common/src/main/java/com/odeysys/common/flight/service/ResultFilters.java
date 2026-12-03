package com.odeysys.common.flight.service;

import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.TripType;

import java.util.List;
import java.util.Locale;

/**
 * Result filters legacy applied after pricing: "baggage fares only" ({@code AirlineService.filterFlightOptionsByBaggage})
 * and, when {@code TT_TS_SETTINGS.FILTER_BY_CABIN_ALLOWED} is on, the searched cabin
 * ({@code AirlineService.filterFlightOptionsByCabinClass}).
 */
public final class ResultFilters {

    /** Legacy {@code AirlineService.ZERO_BAGGAGE}. */
    static final String ZERO_BAGGAGE = "Number 0 Piece Allowed";

    private ResultFilters() {
    }

    /**
     * Keeps offers with adult checked baggage: on the only journey (one way), on both (round trip), on at least one
     * (multi-city).
     */
    public static List<FlightOffer> baggageOnly(List<FlightOffer> offers, TripType tripType) {
        return offers.stream().filter(offer -> {
            List<FlightOffer.Journey> journeys = offer.journeys();
            return switch (tripType) {
                case ONE_WAY -> hasBaggage(journeys.getFirst());
                case ROUND_TRIP -> hasBaggage(journeys.getFirst()) && hasBaggage(journeys.getLast());
                case MULTI_CITY -> journeys.stream().anyMatch(ResultFilters::hasBaggage);
            };
        }).toList();
    }

    private static boolean hasBaggage(FlightOffer.Journey journey) {
        String checkIn = journey.fare().baggageOf(PaxType.ADT).checkIn();
        return checkIn != null && !checkIn.isEmpty() && !checkIn.contains(ZERO_BAGGAGE);
    }

    /**
     * Keeps offers whose journey cabins match the searched cabins (route cabin codes 1 economy, 2 premium economy,
     * 3 business, 4 first). An unknown searched cabin disables the filter, as in legacy.
     */
    public static List<FlightOffer> cabin(List<FlightOffer> offers, FlightSearchQuery query) {
        List<Cabin> searched = query.legs().stream().map(leg -> Cabin.fromCode(leg.cabinClass())).toList();
        if (searched.isEmpty() || searched.contains(null)) {
            return offers;
        }
        return offers.stream().filter(offer -> {
            List<FlightOffer.Journey> journeys = offer.journeys();
            return switch (query.tripType()) {
                case ONE_WAY -> searched.getFirst().matches(journeys.getFirst().cabinClass());
                case ROUND_TRIP -> searched.getFirst().matches(journeys.getFirst().cabinClass())
                        && searched.get(Math.min(1, searched.size() - 1)).matches(journeys.getLast().cabinClass());
                case MULTI_CITY -> {
                    for (int i = 0; i < searched.size(); i++) {
                        if (i >= journeys.size() || !searched.get(i).matches(journeys.get(i).cabinClass())) {
                            yield false;
                        }
                    }
                    yield true;
                }
            };
        }).toList();
    }

    /** Legacy {@code com.ws.services.enums.CabinClass}: keyword substring match on the words of the offer cabin. */
    enum Cabin {
        ECONOMY("economy"), PREMIUM_ECONOMY("premium"), BUSINESS("business"), FIRST_CLASS("first");

        private final String keyword;

        Cabin(String keyword) {
            this.keyword = keyword;
        }

        static Cabin fromCode(String code) {
            if (code == null) {
                return null;
            }
            return switch (code.trim()) {
                case "1" -> ECONOMY;
                case "2" -> PREMIUM_ECONOMY;
                case "3" -> BUSINESS;
                case "4" -> FIRST_CLASS;
                default -> null;
            };
        }

        boolean matches(String offerCabin) {
            if (offerCabin == null) {
                return false;
            }
            String cabin = "PremiumEconomy".equalsIgnoreCase(offerCabin) ? "Premium Economy" : offerCabin;
            boolean match = false;
            boolean premium = false;
            for (String word : cabin.split(" ")) {
                String lowered = word.toLowerCase(Locale.ROOT);
                match |= keyword.contains(lowered);
                premium |= PREMIUM_ECONOMY.keyword.contains(lowered);
            }
            return this == ECONOMY ? match && !premium : match;
        }
    }
}
