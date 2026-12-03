package com.odeysys.portal.flight.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

public record AirportType(String airportCode, String airportName, String cityName,
                          @JsonInclude(JsonInclude.Include.NON_NULL) String countryName) {
}
