package com.ws.services.flight.bean.flightsearch;

import java.io.Serializable;

/** Test stand-in for the legacy class: only the fields the quote mapper reads. */
public class FlightLegs implements Serializable {
    private static final long serialVersionUID = 1L;
    public String origin, originName, originCityName, destination, destinationName, destinationCityName;
    public String depDate, depTime, arrDate, arrTime, depTerminal, arrTerminal, flightTimeStr, journeyDuration;
    public int flightTime;
    public String equipment, carrier, carrierName, flightNumber, operatedByAirline, operatedByAirlineName;
    public Integer numSeatsAvailable;
    public String cabinClass, bookingClass, classOfService;
}
