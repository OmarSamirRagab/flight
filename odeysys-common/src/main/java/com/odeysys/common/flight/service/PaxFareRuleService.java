package com.odeysys.common.flight.service;

import com.odeysys.common.flight.client.ndc.NdcSupplierSettings;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SegmentFareRules;
import com.odeysys.common.flight.model.TripType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Full fare rules of a confirmed flight on the passenger page (port of legacy {@code FareRuleServiceImpl.paxFareRuleCheck}
 * for NDC integration suppliers and {@code FullFareRuleMapperSearchAndPax}): no supplier call, the rules and penalties
 * text kept with the offer is cut into one entry per origin-destination.
 */
@Service
@RequiredArgsConstructor
public class PaxFareRuleService {

    static final String BEGIN_OF_RULES_SEGMENT = "############### rules and penalties for segment ";
    static final String END_OF_RULES_SEGMENT = "------------------------------------------";
    static final String LINE_BREAK = "<br>";

    private final NdcSupplierSettings settings;

    /**
     * @return empty when the supplier does not allow full fare rules or the offer has no rules text (legacy answered
     *         {@code segmentFareRuleMap:null} in both cases)
     */
    public Optional<List<SegmentFareRules>> fareRules(ConfirmedFlight flight) {
        return fareRules(flight.offer(), flight.query());
    }

    /** Whether full fare rules may be shown for the supplier (legacy {@code isFullFareAllowed}). */
    public boolean fullFareRulesAllowed(String supplierName) {
        return settings.of(supplierName).fareAllowed();
    }

    /** The same for a search offer (legacy {@code searchFareRuleCheck}). */
    public Optional<List<SegmentFareRules>> fareRules(FlightOffer offer, FlightSearchQuery query) {
        if (!fullFareRulesAllowed(offer.supplierName()) || offer.journeys().isEmpty()) {
            return Optional.empty();
        }
        // Legacy: one way and multi-city read the option's rules, a round trip the return option's. Every journey of
        // an NDC offer carries the same offer-level list (NdcOfferMapper), so the last journey is equivalent.
        FlightOffer.Journey journey = query.tripType() == TripType.ROUND_TRIP
                ? offer.journeys().getLast() : offer.journeys().getFirst();
        List<String> rules = journey.fare() == null ? null : journey.fare().rulesAndPenalties();
        return Optional.ofNullable(parse(rules, query.count(PaxType.CHD), query.count(PaxType.INF)));
    }

    /**
     * Legacy {@code convertRulesListToFareRuleDto}, line for line: a header line opens an entry, a separator line or
     * the last line closes it, the lines in between are joined with {@code <br>}; the first entry of an
     * origin-destination wins. Legacy quirks kept: origin and destination keep the spaces around them, and lines
     * after a separator without a new header go to no entry. Lines before the first header are skipped (legacy
     * failed with a 500).
     *
     * @return null when there are no rules (legacy {@code segmentFareRuleMap:null})
     */
    static List<SegmentFareRules> parse(List<String> rules, int children, int infants) {
        if (rules == null || rules.isEmpty()) {
            return null;
        }
        Set<String> seen = new HashSet<>();
        List<SegmentFareRules> list = new ArrayList<>();
        String[] current = null;
        StringBuilder desc = null;
        int last = rules.size() - 1;
        for (int i = 0; i < rules.size(); i++) {
            String rule = rules.get(i);
            if (rule == null) {
                continue;
            }
            if (rule.contains(BEGIN_OF_RULES_SEGMENT)) {
                String originDestination = rule.substring(BEGIN_OF_RULES_SEGMENT.length());
                int hashes = originDestination.indexOf("#####");
                if (hashes >= 0) {
                    originDestination = originDestination.substring(0, hashes);
                }
                String[] parts = originDestination.split("->");
                current = new String[]{parts[0], parts.length > 1 ? parts[1] : null};
                desc = new StringBuilder();
                if (i == last) {
                    add(current, desc, seen, list, children, infants);
                }
            } else if (desc == null) {
                continue;
            } else if (rule.contains(END_OF_RULES_SEGMENT) || i == last) {
                if (i == last) {
                    desc.append(rule).append(LINE_BREAK);
                }
                add(current, desc, seen, list, children, infants);
            } else {
                desc.append(rule).append(LINE_BREAK);
            }
        }
        return list;
    }

    private static void add(String[] current, StringBuilder desc, Set<String> seen, List<SegmentFareRules> list,
                            int children, int infants) {
        String key = current[0] + " -> " + current[1];
        if (seen.add(key)) {
            List<SegmentFareRules.Rule> adult = Collections.singletonList(
                    new SegmentFareRules.Rule(null, desc.toString(), null));
            list.add(new SegmentFareRules(current[0], current[1], adult, children > 0 ? adult : null,
                    infants > 0 ? adult : null));
        }
    }
}
