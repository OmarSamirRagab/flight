package com.odeysys.common.flight.offer;

public record SegmentType(AirportType origin, AirportType destination, String departureDateTime,
                          String arrivalDateTime, String departureTerminal, String arrivalTerminal,
                          int flightTimeInMinutes, CarrierType operatingCarrier, CarrierType marketingCarrier,
                          CarrierType platingCarrier, String equipment, Integer availableSeats) {
}
