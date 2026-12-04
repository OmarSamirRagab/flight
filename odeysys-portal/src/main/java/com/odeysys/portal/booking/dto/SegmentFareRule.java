package com.odeysys.portal.booking.dto;

import java.util.List;

/** Legacy {@code SegmentFareRuleDTO}: child and infant rules are null when no child or infant travels. */
public record SegmentFareRule(String origin, String destination, List<FareRule> adultFareRules,
                              List<FareRule> childFareRules, List<FareRule> infantFareRules) {
}
