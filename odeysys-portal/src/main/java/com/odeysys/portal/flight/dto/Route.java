package com.odeysys.portal.flight.dto;

import java.util.List;

/** @param dateOfJourney {@code dd-MM-yyyy}; @param cabinClass legacy code {@code 1}..{@code 4} */
public record Route(List<Airport> origins, Airport destination, String dateOfJourney, String cabinClass,
                    List<String> rbd) {
}
