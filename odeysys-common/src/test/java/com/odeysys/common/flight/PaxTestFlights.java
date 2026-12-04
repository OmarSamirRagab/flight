package com.odeysys.common.flight;

import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SupplierOfferState;
import com.odeysys.common.flight.model.TripType;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Confirmed flights for the passenger-step tests. */
public final class PaxTestFlights {

    private PaxTestFlights() {
    }

    /** One journey per leg (origin, destination pairs), first departure at {@code departure}, one segment each. */
    public static ConfirmedFlight flight(String supplier, TripType tripType, LocalDateTime departure,
                                         ConfirmedOfferFlags flags, List<String> rules, int adults, int children,
                                         int infants, String... airports) {
        List<FlightOffer.Journey> journeys = new ArrayList<>();
        List<FlightSearchQuery.Leg> legs = new ArrayList<>();
        for (int i = 0; i + 1 < airports.length; i += 2) {
            LocalDateTime dep = departure.plusDays(i);
            FlightOffer.Segment segment = new FlightOffer.Segment(airports[i], airports[i + 1], dep, dep.plusHours(2),
                    null, null, 120, "XY", "100", "XY", "100", null, new FlightOffer.SegmentFare("Y", "K", "ECO"));
            journeys.add(new FlightOffer.Journey(airports[i], airports[i + 1], 0, "Economy", "XY", List.of(segment),
                    new FlightOffer.JourneyFare("ECO", null, rules, List.of())));
            legs.add(new FlightSearchQuery.Leg(airports[i], airports[i + 1], dep.toLocalDate(), "Economy", List.of()));
        }
        FlightOffer offer = new FlightOffer(supplier, 0, 42, "Refundable", journeys,
                List.of(new FlightOffer.PaxFare(PaxType.ADT, adults, new BigDecimal("100"), new BigDecimal("20"))),
                new FlightOffer.Price(new BigDecimal("100"), new BigDecimal("20"), new BigDecimal("120"), "EGP",
                        new BigDecimal("120"), "EGP", BigDecimal.ONE), null, null, false, true,
                new SupplierOfferState("ndc", "Svc", "EGY", "search-resp", "OFF-C", List.of("J1")),
                new FlightOffer.Pricing(Map.of(), new BigDecimal("10"), new BigDecimal("4"), new BigDecimal("2"),
                        new BigDecimal("132"), new BigDecimal("7"), null));
        FlightSearchQuery query = new FlightSearchQuery(tripType, legs, adults, children, infants);
        return new ConfirmedFlight(7, "AGN1", tripType, false, "search-resp", new BigDecimal("5"), query, offer,
                "fc-resp", "OFF-C", flags, false, Instant.parse("2026-12-03T10:00:00Z"));
    }

    public static ConfirmedFlight oneWay(String supplier, ConfirmedOfferFlags flags) {
        return flight(supplier, TripType.ONE_WAY, LocalDateTime.of(2027, 1, 10, 8, 0), flags, null, 1, 0, 0,
                "CAI", "JED");
    }
}
