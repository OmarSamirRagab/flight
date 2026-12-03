package com.odeysys.common.flight.model;

/** Ids of a searched airport ({@code TT_AIRPORT_DETAILS}). */
public record AirportRef(String airportCode, int airportId, Integer countryId) {
}
