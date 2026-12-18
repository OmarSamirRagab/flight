package com.odeysys.common.flight.offer;

import java.util.Collection;

public record JourneyType(String origin, String destination, int numberOfStops,
                          Collection<String> segmentReferenceIds, String cabinClass) {
}
