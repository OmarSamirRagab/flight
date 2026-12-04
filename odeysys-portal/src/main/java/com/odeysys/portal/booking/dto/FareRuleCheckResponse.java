package com.odeysys.portal.booking.dto;

import java.util.List;

/**
 * {@code GET /v2/booking/fare-rule-check-pax} (legacy {@code FareRuleResponseDTO}): {@code segmentFareRuleMap} is null
 * when the supplier does not allow full fare rules or the offer has none.
 */
public record FareRuleCheckResponse(List<SegmentFareRule> segmentFareRuleMap) {
}
