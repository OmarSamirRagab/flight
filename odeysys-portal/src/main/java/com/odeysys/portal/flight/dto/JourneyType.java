package com.odeysys.portal.flight.dto;

import java.util.Collection;

public record JourneyType(String origin, String destination, int numberOfStops,
                          Collection<String> segmentReferenceIds, String cabinClass) {
}
