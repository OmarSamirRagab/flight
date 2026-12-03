package com.odeysys.common.flight.model;

import java.util.ArrayList;
import java.util.List;

/**
 * An origin-destination pair of a search, as legacy {@code FlightRestService.populateAirportRoutes} built them for deal
 * and promo codes: one way the first leg, round trip the first leg and its reverse, multi-city every leg.
 */
public record AirportRoute(String origin, String destination) {

    public static List<AirportRoute> of(FlightSearchQuery query) {
        List<AirportRoute> routes = new ArrayList<>();
        if (query.legs().isEmpty()) {
            return routes;
        }
        FlightSearchQuery.Leg first = query.legs().getFirst();
        switch (query.tripType()) {
            case ONE_WAY -> routes.add(new AirportRoute(first.origin(), first.destination()));
            case ROUND_TRIP -> {
                routes.add(new AirportRoute(first.origin(), first.destination()));
                routes.add(new AirportRoute(first.destination(), first.origin()));
            }
            case MULTI_CITY -> query.legs().forEach(leg -> routes.add(new AirportRoute(leg.origin(), leg.destination())));
        }
        return routes;
    }
}
