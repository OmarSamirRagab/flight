package com.odeysys.common.flight.service;

import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.repository.AirlineRuleRepository;
import com.odeysys.common.flight.repository.AirlineRuleRepository.RuleRow;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Whether the airline rules let this agent hold or book an offer: port of legacy
 * {@code FlightRestService.validateBookAndHold} ({@code checkOneWayHold}, {@code checkRoundTripHold} and helpers) with
 * the same order of checks. Any error (no supplier row, no domestic/international row, unreadable value) answers false,
 * as legacy caught every exception.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BookingActionRules {

    /** Legacy {@code BookingActionEnum} with its {@code RULE_TYPE}. */
    public enum Action {
        HOLD("0"), BOOK("2");

        private final String ruleType;

        Action(String ruleType) {
            this.ruleType = ruleType;
        }
    }

    /** Countries of one searched leg ({@code TT_AIRPORT_DETAILS.COUNTRY_ID}), null when unknown. */
    public record LegCountries(Integer origin, Integer destination) {
        boolean domestic() {
            return origin != null && origin.equals(destination);
        }
    }

    /**
     * What legacy read from the {@code FlightOption}.
     *
     * @param platingCarrier the first journey's plating carrier (round trip: the onward option's)
     * @param lcc            legacy {@code isLCCFlight}: {@code AIRLINE_TYPE} 0, else 1
     * @param legs           one per searched leg; legacy option-level countries are the first leg's (multi-city: first
     *                       origin, last destination), the multi-city segment check uses each leg
     * @param firstDeparture date of the first segment
     */
    public record Facts(TripType tripType, String platingCarrier, boolean lcc, String supplierName,
                        List<LegCountries> legs, LocalDate firstDeparture) {
    }

    /** The agent: legacy session {@code agencyCode}, {@code branchCode}, {@code agentId}, {@code branchId}. */
    public record Agent(String agencyCode, String branchCode, String agentId, String branchId) {
    }

    private final AirlineRuleRepository repository;

    public boolean allowed(Action action, Facts facts, Agent agent, LocalDate today) {
        try {
            if (facts.tripType() == TripType.ROUND_TRIP) {
                // Legacy checkRoundTripHold: only hold asks for a rule of the airline first.
                if (action == Action.BOOK || hasRule(action, facts)) {
                    return check(action, facts, agent, today);
                }
                return false;
            }
            if (facts.platingCarrier() == null || !hasRule(action, facts)) {
                return false;
            }
            return check(action, facts, agent, today);
        } catch (RuntimeException e) {
            log.warn("[BookingActionRules][allowed] {} {}: {}", action, facts.supplierName(), e.toString());
            return false;
        }
    }

    private boolean hasRule(Action action, Facts facts) {
        return repository.hasRule(action.ruleType, facts.platingCarrier(), airlineType(facts));
    }

    private boolean check(Action action, Facts facts, Agent agent, LocalDate today) {
        if (!domesticOrInternationalAllowed(action, facts)) {
            return false;
        }
        // The branch must have the airline assigned, then the agency / supplier restrictions apply.
        if (existingRules(action, facts, agent, agent.branchId()).isEmpty()) {
            return false;
        }
        List<RuleRow> restrictions = existingRules(action, facts, agent, null);
        if (!restrictions.isEmpty()) {
            if (action != Action.BOOK) {
                return false;
            }
            return facts.tripType() == TripType.MULTI_CITY
                    ? multiCityAvailable(restrictions.getFirst(), facts.legs())
                    : available(restrictions.getFirst(), optionDomestic(facts));
        }
        // Legacy validateHoldBooking: compareDates is false only when departure equals today.
        return action != Action.HOLD || !facts.firstDeparture().equals(today);
    }

    /** Legacy {@code checkInternationalOrDomesticAirline}: only for booking; the first row decides. */
    private boolean domesticOrInternationalAllowed(Action action, Facts facts) {
        if (action != Action.BOOK) {
            return true;
        }
        List<RuleRow> rows = repository.domesticInternational(Action.BOOK.ruleType, facts.platingCarrier(),
                airlineType(facts));
        RuleRow row = rows.getFirst();
        int dom = Integer.parseInt(String.valueOf(row.isDomestic()));
        int inter = Integer.parseInt(String.valueOf(row.isInternational()));
        return optionDomestic(facts) ? dom != 0 : inter != 0;
    }

    /** Legacy {@code checkExistanceRuleMap}; the supplier id is looked up first, as legacy did. */
    private List<RuleRow> existingRules(Action action, Facts facts, Agent agent, String branchId) {
        String supplierId = String.valueOf(repository.findSupplierId(facts.supplierName()).orElseThrow());
        String airlineType = airlineType(facts);
        if (branchId != null) {
            return repository.branchRules(action.ruleType, facts.platingCarrier(), branchId, airlineType);
        }
        if (agent.branchCode() == null || agent.agencyCode() != null) {
            return repository.agencyAndSupplierRules(agent.agentId(), facts.platingCarrier(), action.ruleType,
                    airlineType, supplierId);
        }
        return repository.supplierRules(facts.platingCarrier(), action.ruleType, supplierId);
    }

    /** Legacy {@code validateBookingAvailability}: a rule blocks domestic (IS_DOMESTIC 1) or international trips. */
    private static boolean available(RuleRow row, boolean domestic) {
        int dom = Integer.parseInt(String.valueOf(row.isDomestic()));
        int inter = Integer.parseInt(String.valueOf(row.isInternational()));
        return domestic ? dom != 1 : inter != 1;
    }

    /** Legacy {@code validateBookingMultiCityAvailability}: over the legs of the trip. */
    private static boolean multiCityAvailable(RuleRow row, List<LegCountries> legs) {
        int dom = Integer.parseInt(String.valueOf(row.isDomestic()));
        int inter = Integer.parseInt(String.valueOf(row.isInternational()));
        boolean anyDomestic = legs.stream().anyMatch(LegCountries::domestic);
        boolean anyInternational = legs.stream().anyMatch(leg -> !leg.domestic());
        return !(dom == 1 && anyDomestic) && !(inter == 1 && anyInternational);
    }

    /** Option-level countries: first leg (multi-city: first origin, last destination). */
    static boolean optionDomestic(Facts facts) {
        if (facts.legs().isEmpty()) {
            return false;
        }
        Integer origin = facts.legs().getFirst().origin();
        Integer destination = facts.tripType() == TripType.MULTI_CITY
                ? facts.legs().getLast().destination() : facts.legs().getFirst().destination();
        return origin != null && Objects.equals(origin, destination);
    }

    private static String airlineType(Facts facts) {
        return facts.lcc() ? "0" : "1";
    }
}
