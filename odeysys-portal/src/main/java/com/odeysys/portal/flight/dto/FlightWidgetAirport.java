package com.odeysys.portal.flight.dto;

/** Legacy {@code FlightWidgetAirport}. */
public record FlightWidgetAirport(Integer id, String name, String iataCode, String displayName, String cityName,
                                  String countryName) {
}
