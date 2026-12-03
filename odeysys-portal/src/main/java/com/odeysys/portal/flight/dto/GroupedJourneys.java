package com.odeysys.portal.flight.dto;

import java.util.List;
import java.util.Map;

/** Round-trip groups: alternatives by onward and by return journey. */
public record GroupedJourneys(Map<String, List<String>> onwardJourneys, Map<String, List<String>> returnJourneys) {
}
