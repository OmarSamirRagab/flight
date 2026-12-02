package com.odeysys.common.flight.pricing;

import java.time.LocalDate;
import java.util.Map;

/**
 * What a pricing rule can test about one offer and the searching agent: legacy {@code RulesCommonBean} (who and
 * when) and {@code RulesFlightBean} (the offer), whose attribute names are the keys of {@code attributes}.
 * Value types follow the legacy fields: String, Integer, Double, LocalDate (legacy Date at 00:00),
 * {@code List<String>} or {@code List<Integer>}.
 *
 * @param agencyId the session agency group id (legacy {@code agentId}); null for branch staff
 * @param segments number of segments of the offer (legacy {@code numOfSegments}, for per-segment amounts)
 */
public record RuleFacts(String countryId, String agencyId, String branchId, LocalDate today, int segments,
                        Map<String, Object> attributes) {

    public Object get(String attribute) {
        return attributes.get(attribute);
    }
}
