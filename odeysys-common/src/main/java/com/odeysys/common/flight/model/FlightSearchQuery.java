package com.odeysys.common.flight.model;

import java.time.LocalDate;
import java.util.List;

/**
 * A flight search, independent of any supplier. For a round trip the second leg is the way back.
 *
 * @param legs one per searched flight: one for one way, two for a round trip, two or more for multi-city
 * @param baggageFareOnly the "baggage fares only" search filter
 * @param preferredAirlines airline codes of the search form's preferred airlines (legacy {@code prefAirlines}), never null
 */
public record FlightSearchQuery(TripType tripType, List<Leg> legs, int adults, int children, int infants,
                                boolean baggageFareOnly, List<String> preferredAirlines) {

    public FlightSearchQuery {
        legs = List.copyOf(legs);
        preferredAirlines = preferredAirlines == null ? List.of()
                : preferredAirlines.stream().filter(java.util.Objects::nonNull).toList();
    }

    public FlightSearchQuery(TripType tripType, List<Leg> legs, int adults, int children, int infants,
                             boolean baggageFareOnly) {
        this(tripType, legs, adults, children, infants, baggageFareOnly, List.of());
    }

    public FlightSearchQuery(TripType tripType, List<Leg> legs, int adults, int children, int infants) {
        this(tripType, legs, adults, children, infants, false);
    }

    /** @param cabinClass legacy cabin class name (e.g. {@code Economy}); @param rbd preferred booking classes */
    public record Leg(String origin, String destination, LocalDate date, String cabinClass, List<String> rbd) {
        public Leg {
            rbd = rbd == null ? List.of() : List.copyOf(rbd);
        }
    }

    public int count(PaxType type) {
        return switch (type) {
            case ADT -> adults;
            case CHD -> children;
            case INF -> infants;
        };
    }

    public int totalPassengers() {
        return adults + children + infants;
    }
}
