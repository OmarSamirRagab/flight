package com.odeysys.common.flight.offer;

import com.fasterxml.jackson.annotation.JsonInclude;

public record AirportType(String airportCode, String airportName, String cityName,
                          @JsonInclude(JsonInclude.Include.NON_NULL) String countryName) {
}
