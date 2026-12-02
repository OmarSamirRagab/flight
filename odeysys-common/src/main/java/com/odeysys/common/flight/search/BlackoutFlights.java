package com.odeysys.common.flight.search;

import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.jdbc.JdbcTimes;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Blacklisted flights ({@code TT_TS_BLACKLIST_FLIGHTS}): port of the blacklist part of legacy
 * {@code AirHelperUtil.validateBlackListAndTagRBDChecks}, which removes offers after pricing. The tag and RBD parts
 * are not ported: tags never reached the REST response and the RBD list was always empty (see README).
 * <p>
 * Legacy behaviour kept on purpose: the travel date is the searched date (not the segment's), the validity window is
 * inclusive, an airline row with no flight numbers matches the route on any segment of an offer that contains the
 * airline, POS matches carry over into the airport/country test, and airline codes compare case-sensitively.
 */
@Component
@RequiredArgsConstructor
public class BlackoutFlights {

    private final JdbcClient jdbc;

    /**
     * @param airlineCode     {@code TT_TS_AIRLINES.AIRLINE_CODE} of {@code AIRLINE_ID}, "" when unknown
     * @param flightNumbers   {@code FLIGHT_NO} split as legacy did; empty = every flight of the airline
     * @param byCountry       {@code IS_COUNTRY_SELECTED}: countries instead of airports
     * @param places          airports (codes) or countries (ids), with {@code source} true = origin
     * @param posCountries    {@code TT_TS_BLACKLIST_FLIGHT_COUNTRY_POS.POS_ID}
     */
    public record Rule(String airlineCode, List<String> flightNumbers, LocalDateTime validFrom, LocalDateTime validTo,
                       boolean byCountry, List<Place> places, List<String> posCountries) {
    }

    public record Place(String value, boolean source) {
    }

    public List<Rule> activeRules() {
        record Row(int id, String airline, String flightNo, LocalDateTime from, LocalDateTime to, boolean byCountry) {
        }
        List<Row> rows = jdbc.sql("""
                        SELECT b.BOFLIGHT_ID, COALESCE(a.AIRLINE_CODE, ''), b.FLIGHT_NO, b.VALID_FROM, b.VALID_TO,
                               b.IS_COUNTRY_SELECTED
                        FROM TT_TS_BLACKLIST_FLIGHTS b LEFT JOIN TT_TS_AIRLINES a ON a.CONTENT_ID = b.AIRLINE_ID
                        WHERE b.STATUS = 1 AND b.APPROVAL_STATUS = 1
                        ORDER BY b.LAST_MOD_TIME DESC""")
                .query((rs, n) -> new Row(rs.getInt(1), rs.getString(2), rs.getString(3),
                        JdbcTimes.localDateTime(rs, 4), JdbcTimes.localDateTime(rs, 5), rs.getInt(6) == 1))
                .list();
        if (rows.isEmpty()) {
            return List.of();
        }
        List<Integer> ids = rows.stream().map(Row::id).toList();
        Map<Integer, List<Place>> airports = new HashMap<>();
        jdbc.sql("""
                        SELECT ba.BOFLIGHT_ID, ad.AIRPORT_CODE, ba.IS_SOURCE
                        FROM TT_TS_BLACKLIST_FLIGHT_AIRPORT ba
                        LEFT JOIN TT_AIRPORT_DETAILS ad ON CAST(ad.AIRPORT_ID AS CHAR) = ba.AIRPORT_ID
                        WHERE ba.BOFLIGHT_ID IN (:ids)""")
                .param("ids", ids)
                .query((rs, n) -> airports.computeIfAbsent(rs.getInt(1), k -> new ArrayList<>())
                        .add(new Place(rs.getString(2), rs.getInt(3) == 0)))
                .list();
        Map<Integer, List<Place>> countries = new HashMap<>();
        jdbc.sql("SELECT BOFLIGHT_ID, COUNTRY_ID, IS_SOURCE FROM TT_TS_BLACKLIST_FLIGHT_COUNTRY WHERE BOFLIGHT_ID IN (:ids)")
                .param("ids", ids)
                .query((rs, n) -> countries.computeIfAbsent(rs.getInt(1), k -> new ArrayList<>())
                        .add(new Place(String.valueOf(rs.getInt(2)), rs.getInt(3) == 0)))
                .list();
        Map<Integer, List<String>> pos = new HashMap<>();
        jdbc.sql("SELECT BOFLIGHT_ID, POS_ID FROM TT_TS_BLACKLIST_FLIGHT_COUNTRY_POS WHERE BOFLIGHT_ID IN (:ids)")
                .param("ids", ids)
                .query((rs, n) -> pos.computeIfAbsent(rs.getInt(1), k -> new ArrayList<>()).add(rs.getString(2)))
                .list();
        return rows.stream().map(row -> new Rule(row.airline(), flightNumbers(row.flightNo()), row.from(), row.to(),
                row.byCountry(), row.byCountry() ? countries.getOrDefault(row.id(), List.of())
                : airports.getOrDefault(row.id(), List.of()), pos.getOrDefault(row.id(), List.of()))).toList();
    }

    /** Legacy: a comma list is split and trimmed (blanks skipped); a single value is kept untrimmed. */
    static List<String> flightNumbers(String value) {
        if (value == null || value.isEmpty()) {
            return List.of();
        }
        if (!value.contains(",")) {
            return List.of(value);
        }
        return Arrays.stream(value.split(",")).filter(v -> !v.isEmpty()).map(String::trim).toList();
    }

    /**
     * Removes blacklisted offers.
     *
     * @param airportCountries country id (as text) of each airport code, for POS and country rules
     */
    public static List<FlightOffer> filter(List<FlightOffer> offers, FlightSearchQuery query, List<Rule> rules,
                                           Map<String, String> airportCountries) {
        if (rules.isEmpty()) {
            return offers;
        }
        return offers.stream().filter(offer -> !blacklisted(offer, query, rules, airportCountries)).toList();
    }

    private static boolean blacklisted(FlightOffer offer, FlightSearchQuery query, List<Rule> rules,
                                       Map<String, String> countries) {
        List<FlightOffer.Journey> journeys = offer.journeys();
        return switch (query.tripType()) {
            case ONE_WAY -> side(journeys.getFirst(), query.legs().getFirst().date(), rules, countries);
            case ROUND_TRIP -> side(journeys.getFirst(), query.legs().getFirst().date(), rules, countries)
                    || side(journeys.getLast(), query.legs().getLast().date(), rules, countries);
            case MULTI_CITY -> {
                // Legacy checked multi-city only when the offer had one journey per searched leg.
                if (journeys.size() != query.legs().size()) {
                    yield false;
                }
                for (int i = 0; i < journeys.size(); i++) {
                    if (side(journeys.get(i), query.legs().get(i).date(), rules, countries)) {
                        yield true;
                    }
                }
                yield false;
            }
        };
    }

    /** One journey (legacy FlightOption) against every rule. */
    private static boolean side(FlightOffer.Journey journey, LocalDate travelDate, List<Rule> rules,
                                Map<String, String> countries) {
        Set<String> operating = new LinkedHashSet<>();
        for (FlightOffer.Segment segment : journey.segments()) {
            operating.add(operatingCarrier(segment));
        }
        for (FlightOffer.Segment segment : journey.segments()) {
            for (Rule rule : rules) {
                if (!operating.contains(rule.airlineCode())) {
                    continue;
                }
                boolean hit;
                if (!rule.flightNumbers().isEmpty()) {
                    hit = routeAndDateMatch(rule, segment, travelDate, countries)
                            && operatingCarrier(segment).equalsIgnoreCase(rule.airlineCode())
                            && rule.flightNumbers().contains(segment.marketingFlightNumber());
                } else {
                    hit = routeAndDateMatch(rule, segment, travelDate, countries);
                }
                if (hit) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Legacy {@code isFlightIsBlackListed} / {@code getBlackListedAirlineFlightNo} route and date rules. */
    static boolean routeAndDateMatch(Rule rule, FlightOffer.Segment segment, LocalDate travelDate,
                                     Map<String, String> countries) {
        if (rule.validFrom() == null || rule.validTo() == null) {
            return false;
        }
        LocalDateTime day = travelDate.atStartOfDay();
        if (day.isBefore(rule.validFrom()) || day.isAfter(rule.validTo())) {
            return false;
        }
        if (rule.posCountries().isEmpty() && rule.places().isEmpty()) {
            return true;
        }
        String originCountry = countries.get(segment.origin());
        String destinationCountry = countries.get(segment.destination());
        boolean origin = false;
        boolean destination = false;
        for (String pos : rule.posCountries()) {
            origin |= pos != null && pos.equalsIgnoreCase(originCountry);
            destination |= pos != null && pos.equalsIgnoreCase(destinationCountry);
        }
        if (origin && destination) {
            return true;
        }
        String originValue = rule.byCountry() ? originCountry : segment.origin();
        String destinationValue = rule.byCountry() ? destinationCountry : segment.destination();
        for (Place place : rule.places()) {
            origin |= place.source() && Objects.equals(place.value(), originValue) && place.value() != null;
            destination |= !place.source() && Objects.equals(place.value(), destinationValue) && place.value() != null;
        }
        return origin && destination;
    }

    /** Legacy: an empty operating carrier falls back to the marketing carrier. */
    private static String operatingCarrier(FlightOffer.Segment segment) {
        String operating = segment.operatingCarrier();
        return operating == null || operating.isEmpty() ? segment.marketingCarrier().trim() : operating.trim();
    }
}
