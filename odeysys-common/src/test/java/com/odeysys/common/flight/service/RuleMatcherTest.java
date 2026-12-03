package com.odeysys.common.flight.service;

import com.odeysys.common.flight.model.PricingRule;
import com.odeysys.common.flight.model.RuleFacts;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class RuleMatcherTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);

    static PricingRule rule(int level, Set<String> branches, boolean excludeBranches, Set<String> orgs,
                            boolean excludeOrgs, List<PricingRule.Criterion> criteria) {
        PricingRule.PaxCharge none = new PricingRule.PaxCharge(null, null, null);
        return new PricingRule(1, PricingRule.MARKUP, TODAY.minusDays(1), TODAY, Set.of("4", "5"), level, branches,
                excludeBranches, orgs, excludeOrgs, criteria, false, none, none, none, List.of());
    }

    private static PricingRule.Criterion c(int relation, String attribute, int type, int operator, String value) {
        return new PricingRule.Criterion(relation, attribute, type, operator, value);
    }

    private static RuleFacts facts(Map<String, Object> attributes) {
        Map<String, Object> all = new HashMap<>(Map.of("supplier", "EgyptAirEgy", "rbd", "Y,KL",
                "journeyType", List.of("International"), "excludeMultiCarrier", "Yes",
                "blackoutOutboundDateList", List.of("2027-01-10"), "travelStartDate", LocalDate.of(2027, 1, 10),
                "flightNo", List.of(910, 911), "noOfPaxAdult", 2, "baseFare", 1000.5));
        all.putAll(attributes);
        return new RuleFacts("4", "10", "3", TODAY, 2, all);
    }

    @Test
    void andBindsTighterThanOr() {
        // supplier IN X || rbd IN Y && tripType IN Z  ==  false || (true && false)
        List<PricingRule.Criterion> criteria = List.of(c(0, "supplier", 4, 0, "Other"), c(1, "rbd", 4, 0, "Y"),
                c(0, "tripType", 5, 0, "OneWay"));
        assertThat(RuleMatcher.condition(criteria, facts(Map.of("tripType", "RoundTrip")))).isFalse();
        assertThat(RuleMatcher.condition(criteria, facts(Map.of("tripType", "OneWay")))).isTrue();
        assertThat(RuleMatcher.condition(List.of(c(0, "supplier", 4, 0, "EgyptAirEgy, Other"),
                c(1, "rbd", 4, 0, "Q")), facts(Map.of()))).isTrue();
    }

    @Test
    void legacyOperatorQuirks() {
        RuleFacts f = facts(Map.of());
        assertThat(RuleMatcher.term(c(0, "rbd", 4, 0, "L"), f)).isTrue(); // substring of "Y,KL"
        assertThat(RuleMatcher.term(c(0, "rbd", 4, 2, "K"), f)).isTrue(); // = on rbd is contains
        assertThat(RuleMatcher.term(c(0, "rbd", 4, 1, "Q,Z"), f)).isTrue();
        assertThat(RuleMatcher.term(c(0, "journeyType", 5, 0, "International"), f)).isTrue();
        assertThat(RuleMatcher.term(c(0, "journeyType", 5, 1, "International"), f)).isTrue(); // always true
        assertThat(RuleMatcher.term(c(0, "excludeMultiCarrier", 8, 2, "Yes"), f)).isFalse(); // = means !=
        assertThat(RuleMatcher.term(c(0, "flightNo", 7, 0, "911"), f)).isTrue();
        assertThat(RuleMatcher.term(c(0, "flightNo", 7, 1, "911"), f)).isFalse();
        assertThat(RuleMatcher.term(c(0, "noOfPaxAdult", 1, 0, "2"), f)).isFalse(); // HashSet<String>.contains(Integer)
        assertThat(RuleMatcher.term(c(0, "noOfPaxAdult", 1, 7, "2"), f)).isTrue();
        assertThat(RuleMatcher.term(c(0, "baseFare", 6, 10, "1000-2000"), f)).isTrue();
        assertThat(RuleMatcher.term(c(0, "supplier", 4, 8, "\"Egypt.*\""), f)).isTrue();
    }

    @Test
    void datesAndBlackouts() {
        RuleFacts f = facts(Map.of());
        assertThat(RuleMatcher.term(c(0, "blackoutOutboundDate", 3, 10, "01/09/2027-01/11/2027"), f)).isFalse();
        assertThat(RuleMatcher.term(c(0, "blackoutOutboundDate", 3, 10, "02/01/2027-02/03/2027"), f)).isTrue();
        assertThat(RuleMatcher.term(c(0, "travelStartDate", 3, 10, "01/10/2027-01/10/2027"), f)).isTrue();
        assertThat(RuleMatcher.term(c(0, "travelStartDate", 3, 6, "01/10/2027"), f)).isTrue();
        assertThat(RuleMatcher.term(c(0, "travelStartDate", 3, 4, "01/10/2027"), f)).isFalse();
    }

    @Test
    void whoAndWhen() {
        RuleFacts agent = facts(Map.of());
        assertThat(RuleMatcher.whoAndWhen(rule(3, Set.of(), false, Set.of(), false, List.of()), agent)).isTrue();
        assertThat(RuleMatcher.whoAndWhen(rule(2, Set.of(), false, Set.of(), false, List.of()), agent)).isFalse();
        assertThat(RuleMatcher.whoAndWhen(rule(4, Set.of(), false, Set.of(), false, List.of()), agent)).isFalse();
        assertThat(RuleMatcher.whoAndWhen(rule(0, Set.of("3"), true, Set.of(), false, List.of()), agent)).isFalse();
        assertThat(RuleMatcher.whoAndWhen(rule(0, Set.of("3"), false, Set.of(), false, List.of()), agent)).isTrue();
        assertThat(RuleMatcher.whoAndWhen(rule(0, Set.of(), false, Set.of("10"), true, List.of()), agent)).isFalse();
        assertThat(RuleMatcher.whoAndWhen(rule(0, Set.of(), false, Set.of("11"), false, List.of()), agent)).isFalse();
        RuleFacts otherCountry = new RuleFacts("9", "10", "3", TODAY, 1, Map.of());
        assertThat(RuleMatcher.whoAndWhen(rule(0, Set.of(), false, Set.of(), false, List.of()), otherCountry)).isFalse();
        RuleFacts tomorrow = new RuleFacts("4", "10", "3", TODAY.plusDays(1), 1, Map.of());
        assertThat(RuleMatcher.whoAndWhen(rule(0, Set.of(), false, Set.of(), false, List.of()), tomorrow)).isFalse();
    }
}
