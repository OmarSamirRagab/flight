package com.odeysys.common.flight.model;

import java.util.List;

/**
 * Fare rules of one origin-destination of a confirmed offer (legacy {@code SegmentFareRuleDTO}). Origin and
 * destination are the text of the rules header as legacy cut it, surrounding spaces included.
 *
 * @param childRules  null when no child travels; @param infantRules null when no infant travels
 */
public record SegmentFareRules(String origin, String destination, List<Rule> adultRules, List<Rule> childRules,
                               List<Rule> infantRules) {

    /** Legacy {@code FareRuleDTO}: NDC rules only fill {@code ruleDescription}. */
    public record Rule(String heading, String ruleDescription, List<java.util.Map<String, String>> penalityList) {
    }
}
