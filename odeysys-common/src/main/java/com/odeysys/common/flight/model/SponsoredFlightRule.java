package com.odeysys.common.flight.model;

/**
 * A sponsored flight for a point of sale ({@code TT_TS_SPONSORED_FLIGHT_POS} + {@code TT_TS_SPONSORED_FLIGHTS}).
 *
 * @param routeKey  {@code "<credentialId>,<ORG>-<DST>,..."}, one pair per segment
 * @param flightNo  marketing flight number, empty or null for any flight of the airline
 * @param validFrom first travel day, {@code yyyy-MM-dd}; @param validTo last travel day, {@code yyyy-MM-dd}
 */
public record SponsoredFlightRule(String routeKey, String airlineCode, String flightNo, String validFrom,
                                  String validTo) {
}
