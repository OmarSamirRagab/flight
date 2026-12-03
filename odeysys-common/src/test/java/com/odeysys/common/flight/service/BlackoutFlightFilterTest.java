package com.odeysys.common.flight.service;

import com.odeysys.common.flight.model.BlackoutPlace;
import com.odeysys.common.flight.model.BlackoutRule;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.SupplierOfferState;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.repository.BlackoutFlightRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class BlackoutFlightFilterTest {

    private static final LocalDate OUT = LocalDate.of(2027, 1, 10);
    private static final LocalDate BACK = LocalDate.of(2027, 1, 20);
    private static final Map<String, String> COUNTRIES = Map.of("CAI", "4", "JED", "9", "DOH", "8");

    /** @param legs "ORIG-DEST-OPERATING-FLIGHTNO" */
    private static FlightOffer.Journey journey(String... legs) {
        List<FlightOffer.Segment> segments = new ArrayList<>();
        LocalDateTime dep = OUT.atTime(8, 0);
        for (String leg : legs) {
            String[] p = leg.split("-");
            segments.add(new FlightOffer.Segment(p[0], p[1], dep, dep.plusHours(2), null, null, 120, "XX", p[3], p[2],
                    p[3], null, new FlightOffer.SegmentFare("Y", "K", null)));
            dep = dep.plusHours(4);
        }
        return new FlightOffer.Journey(segments.getFirst().origin(), segments.getLast().destination(), 0, "Economy",
                "XX", segments, new FlightOffer.JourneyFare(null, null, null, List.of()));
    }

    private static FlightOffer offer(FlightOffer.Journey... journeys) {
        return new FlightOffer("S", 0, 1, null, List.of(journeys), List.of(),
                new FlightOffer.Price(BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ONE, "EGP", BigDecimal.ONE, "EGP",
                        BigDecimal.ONE), null, null, false, true,
                new SupplierOfferState("ndc", "X", "EGY", "r", "o", List.of("J")), null);
    }

    private static FlightSearchQuery oneWay() {
        return new FlightSearchQuery(TripType.ONE_WAY, List.of(new FlightSearchQuery.Leg("CAI", "JED", OUT, "1", List.of())),
                1, 0, 0);
    }

    private static BlackoutRule rule(String airline, String flightNo, LocalDate from, LocalDate to,
                                     boolean byCountry, List<BlackoutPlace> places, List<String> pos) {
        return new BlackoutRule(airline, BlackoutFlightRepository.flightNumbers(flightNo), from.atStartOfDay(),
                to.atStartOfDay(), byCountry, places, pos);
    }

    @Test
    void airlineWithoutRoutesIsBlockedInsideInclusiveDateWindow() {
        FlightOffer qr = offer(journey("CAI-DOH-QR-1310", "DOH-JED-QR-1190"));
        FlightOffer ms = offer(journey("CAI-JED-MS-641"));
        BlackoutRule window = rule("QR", null, OUT, OUT, false, List.of(), List.of());
        assertThat(BlackoutFlightFilter.filter(List.of(qr, ms), oneWay(), List.of(window), COUNTRIES)).containsExactly(ms);
        BlackoutRule later = rule("QR", null, OUT.plusDays(1), OUT.plusDays(5), false, List.of(), List.of());
        assertThat(BlackoutFlightFilter.filter(List.of(qr), oneWay(), List.of(later), COUNTRIES)).containsExactly(qr);
        BlackoutRule lowerCase = rule("qr", null, OUT, OUT, false, List.of(), List.of()); // case-sensitive
        assertThat(BlackoutFlightFilter.filter(List.of(qr), oneWay(), List.of(lowerCase), COUNTRIES)).containsExactly(qr);
    }

    @Test
    void flightNumberRuleNeedsTheOperatingAirlineAndTheNumber() {
        FlightOffer qr = offer(journey("CAI-DOH-QR-1310", "DOH-JED-QR-1190"));
        assertThat(BlackoutFlightFilter.filter(List.of(qr), oneWay(),
                List.of(rule("QR", "1190", OUT, OUT, false, List.of(), List.of())), COUNTRIES)).isEmpty();
        assertThat(BlackoutFlightFilter.filter(List.of(qr), oneWay(),
                List.of(rule("QR", "999", OUT, OUT, false, List.of(), List.of())), COUNTRIES)).containsExactly(qr);
    }

    @Test
    void airportAndCountryRoutesAndPosCarryOver() {
        FlightOffer offer = offer(journey("CAI-JED-MS-641"));
        BlackoutRule airports = rule("MS", null, OUT, OUT, false,
                List.of(new BlackoutPlace("CAI", true), new BlackoutPlace("JED", false)), List.of());
        assertThat(BlackoutFlightFilter.filter(List.of(offer), oneWay(), List.of(airports), COUNTRIES)).isEmpty();
        BlackoutRule reversed = rule("MS", null, OUT, OUT, false,
                List.of(new BlackoutPlace("JED", true), new BlackoutPlace("CAI", false)), List.of());
        assertThat(BlackoutFlightFilter.filter(List.of(offer), oneWay(), List.of(reversed), COUNTRIES)).containsExactly(offer);
        BlackoutRule countries = rule("MS", null, OUT, OUT, true,
                List.of(new BlackoutPlace("4", true), new BlackoutPlace("9", false)), List.of());
        assertThat(BlackoutFlightFilter.filter(List.of(offer), oneWay(), List.of(countries), COUNTRIES)).isEmpty();
        // POS matches the origin country; the airport rows then supply the destination (legacy carry-over).
        BlackoutRule posPlusAirport = rule("MS", null, OUT, OUT, false,
                List.of(new BlackoutPlace("JED", false)), List.of("4"));
        assertThat(BlackoutFlightFilter.filter(List.of(offer), oneWay(), List.of(posPlusAirport), COUNTRIES)).isEmpty();
    }

    @Test
    void roundTripChecksTheReturnAgainstTheReturnDate() {
        FlightOffer rt = offer(journey("CAI-JED-MS-641"), journey("JED-CAI-SV-300"));
        FlightSearchQuery query = new FlightSearchQuery(TripType.ROUND_TRIP, List.of(
                new FlightSearchQuery.Leg("CAI", "JED", OUT, "1", List.of()),
                new FlightSearchQuery.Leg("JED", "CAI", BACK, "1", List.of())), 1, 0, 0);
        assertThat(BlackoutFlightFilter.filter(List.of(rt), query,
                List.of(rule("SV", null, BACK, BACK, false, List.of(), List.of())), COUNTRIES)).isEmpty();
        assertThat(BlackoutFlightFilter.filter(List.of(rt), query,
                List.of(rule("SV", null, OUT, OUT, false, List.of(), List.of())), COUNTRIES)).containsExactly(rt);
    }
}
