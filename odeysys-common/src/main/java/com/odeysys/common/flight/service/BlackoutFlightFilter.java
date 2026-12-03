package com.odeysys.common.flight.service;

import com.odeysys.common.flight.model.BlackoutPlace;
import com.odeysys.common.flight.model.BlackoutRule;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;

import java.time.LocalDate;
import java.time.LocalDateTime;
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
public final class BlackoutFlightFilter {

    private BlackoutFlightFilter() {
    }

    /**
     * Removes blacklisted offers.
     *
     * @param airportCountries country id (as text) of each airport code, for POS and country rules
     */
    public static List<FlightOffer> filter(List<FlightOffer> offers, FlightSearchQuery query, List<BlackoutRule> rules,
                                           Map<String, String> airportCountries) {
        if (rules.isEmpty()) {
            return offers;
        }
        return offers.stream().filter(offer -> !blacklisted(offer, query, rules, airportCountries)).toList();
    }

    private static boolean blacklisted(FlightOffer offer, FlightSearchQuery query, List<BlackoutRule> rules,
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
    private static boolean side(FlightOffer.Journey journey, LocalDate travelDate, List<BlackoutRule> rules,
                                Map<String, String> countries) {
        Set<String> operating = new LinkedHashSet<>();
        for (FlightOffer.Segment segment : journey.segments()) {
            operating.add(operatingCarrier(segment));
        }
        for (FlightOffer.Segment segment : journey.segments()) {
            for (BlackoutRule rule : rules) {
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
    static boolean routeAndDateMatch(BlackoutRule rule, FlightOffer.Segment segment, LocalDate travelDate,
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
        for (BlackoutPlace place : rule.places()) {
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
