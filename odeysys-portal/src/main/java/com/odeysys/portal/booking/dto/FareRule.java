package com.odeysys.portal.booking.dto;

import java.util.List;
import java.util.Map;

/** Legacy {@code FareRuleDTO}; NDC rules only fill {@code ruleDescription} (nulls are written, as legacy did). */
public record FareRule(String heading, String ruleDescription, List<Map<String, String>> penalityList) {
}
