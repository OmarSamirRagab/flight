package com.odeysys.portal.flight.dto;

import java.util.List;

/** @param tripType {@code OneWay}, {@code RoundTrip} or {@code MultiCity}; counts are strings as in legacy */
public record SearchRequest(OrganizationSelection entity, String tripType, String noOfAdults,
                            String noOfChildren, String noOfInfants, Filters filters, List<Route> routes) {
}
