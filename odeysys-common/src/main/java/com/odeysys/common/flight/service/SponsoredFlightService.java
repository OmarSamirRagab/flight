package com.odeysys.common.flight.service;

import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.SponsoredFlightRule;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.repository.SponsoredFlightRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Sponsored flight of a search result ({@code properties.sponsored}): the first offer, in result order, that matches
 * an active sponsored flight of the agency's point of sale for the trip type. The result is not reordered.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SponsoredFlightService {

    private final SponsoredFlightRepository repository;

    /**
     * @param countryId session country id (point of sale)
     * @param offers    final result by offer id, in display order
     * @return the sponsored offer id, or null
     */
    public String sponsoredOfferId(String countryId, TripType tripType, Map<String, FlightOffer> offers) {
        if (offers.isEmpty() || countryId == null || tripType == null) {
            return null;
        }
        try {
            List<SponsoredFlightRule> rules = repository.activeRules(Integer.parseInt(countryId.trim()),
                    tripTypeCode(tripType));
            return firstSponsored(group(rules), offers);
        } catch (NumberFormatException e) {
            return null;
        } catch (RuntimeException e) {
            log.error("[SponsoredFlightService][sponsoredOfferId] sponsored flights skipped", e);
            return null;
        }
    }

    static int tripTypeCode(TripType tripType) {
        return switch (tripType) {
            case ONE_WAY -> 1;
            case ROUND_TRIP -> 2;
            case MULTI_CITY -> 3;
        };
    }

    /** Rules by normalised route key ({@code "<credentialId>,<ORG>-<DST>,..."}, parts trimmed and upper-cased). */
    static Map<String, List<SponsoredFlightRule>> group(List<SponsoredFlightRule> rules) {
        Map<String, List<SponsoredFlightRule>> byKey = new HashMap<>();
        for (SponsoredFlightRule rule : rules) {
            if (rule.routeKey() != null) {
                byKey.computeIfAbsent(normalise(rule.routeKey()), k -> new ArrayList<>()).add(rule);
            }
        }
        return byKey;
    }

    private static String normalise(String routeKey) {
        List<String> parts = new ArrayList<>();
        for (String part : routeKey.split(",", -1)) {
            parts.add(part.trim().toUpperCase(Locale.ROOT));
        }
        return String.join(",", parts);
    }

    static String routeKey(FlightOffer offer) {
        StringBuilder key = new StringBuilder().append(offer.credentialId());
        offer.journeys().forEach(journey -> journey.segments().forEach(segment -> key.append(',')
                .append(code(segment.origin())).append('-').append(code(segment.destination()))));
        return key.toString();
    }

    private static String code(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    static String firstSponsored(Map<String, List<SponsoredFlightRule>> rules, Map<String, FlightOffer> offers) {
        if (rules.isEmpty()) {
            return null;
        }
        for (Map.Entry<String, FlightOffer> entry : offers.entrySet()) {
            List<SponsoredFlightRule> candidates = rules.get(routeKey(entry.getValue()));
            if (candidates != null && candidates.stream().anyMatch(rule -> matches(rule, entry.getValue()))) {
                return entry.getKey();
            }
        }
        return null;
    }

    /**
     * Every segment departs and arrives within the rule's days and is marketed by its airline; a rule with a flight
     * number also needs one segment with that marketing flight number.
     */
    static boolean matches(SponsoredFlightRule rule, FlightOffer offer) {
        List<FlightOffer.Segment> segments = offer.journeys().stream().flatMap(j -> j.segments().stream()).toList();
        if (segments.isEmpty() || rule.validFrom() == null || rule.validTo() == null) {
            return false;
        }
        for (FlightOffer.Segment segment : segments) {
            if (!withinDays(rule, segment.departure()) || !withinDays(rule, segment.arrival())
                    || segment.marketingCarrier() == null
                    || !segment.marketingCarrier().equalsIgnoreCase(rule.airlineCode())) {
                return false;
            }
        }
        return rule.flightNo() == null || rule.flightNo().isEmpty() || segments.stream()
                .anyMatch(s -> rule.flightNo().equalsIgnoreCase(s.marketingFlightNumber()));
    }

    private static boolean withinDays(SponsoredFlightRule rule, java.time.LocalDateTime time) {
        if (time == null) {
            return false;
        }
        String day = time.toLocalDate().toString();
        return day.compareTo(rule.validFrom()) >= 0 && day.compareTo(rule.validTo()) <= 0;
    }
}
