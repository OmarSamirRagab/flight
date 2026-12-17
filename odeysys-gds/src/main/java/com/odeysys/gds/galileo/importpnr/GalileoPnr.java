package com.odeysys.gds.galileo.importpnr;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * What the connector needs of a universal record between its calls.
 *
 * @param version  of the universal record: a change must name the current one
 * @param segments in itinerary order
 */
record GalileoPnr(String recordLocator, String reservationLocator, String providerLocator, int version,
                  List<Traveler> travelers, List<Segment> segments, List<StoredFare> fares) {

    GalileoPnr {
        travelers = List.copyOf(travelers);
        segments = List.copyOf(segments);
        fares = List.copyOf(fares);
    }

    /** @param type Galileo's passenger type: ADT, CNN or INF */
    record Traveler(String key, String type, int age, String firstName, String lastName) {

        @Override
        public String toString() {
            return "Traveler[" + type + "]";
        }
    }

    /**
     * @param departure as Galileo wrote it, with its offset
     * @param extra     attributes the pricing sends back as they came (distance, availability source, ...)
     */
    record Segment(String key, String group, String carrier, String flightNumber, String origin, String destination,
                   String departure, String arrival, String cabinClass, String bookingClass, String status,
                   int flightMinutes, String departureTerminal, String arrivalTerminal, String equipment,
                   String operatingCarrier, String operatingFlightNumber, Map<String, String> extra) {

        LocalDateTime departs() {
            return LocalDateTime.parse(departure.substring(0, 19));
        }

        LocalDateTime arrives() {
            return LocalDateTime.parse(arrival.substring(0, 19));
        }

        /** The same flight in the same class, whatever keys Galileo gives it now. */
        boolean sameFlight(Segment other) {
            return carrier.equals(other.carrier) && flightNumber.equals(other.flightNumber)
                    && origin.equals(other.origin) && destination.equals(other.destination)
                    && departs().equals(other.departs()) && bookingClass.equals(other.bookingClass);
        }
    }

    /**
     * A fare stored on the record.
     *
     * @param group      fares of one group are deleted together; 0 when Galileo did not say
     * @param travelers  how many travelers it covers
     * @param totalPrice for one traveler, with its currency ("EGP1234.00")
     */
    record StoredFare(String key, int group, String travelerRef, int travelers, String totalPrice,
                      String pricingMethod, String type, List<String> fareBases) {
    }

    /** Galileo groups the segments of one journey. */
    List<List<Segment>> journeys() {
        List<List<Segment>> journeys = new ArrayList<>();
        String group = null;
        for (Segment segment : segments) {
            if (journeys.isEmpty() || !segment.group().equals(group)) {
                journeys.add(new ArrayList<>());
                group = segment.group();
            }
            journeys.getLast().add(segment);
        }
        return journeys;
    }

    boolean sameFlights(GalileoPnr other) {
        if (segments.size() != other.segments.size()) {
            return false;
        }
        for (int i = 0; i < segments.size(); i++) {
            if (!segments.get(i).sameFlight(other.segments.get(i))) {
                return false;
            }
        }
        return true;
    }

    @Override
    public String toString() {
        return "GalileoPnr[" + providerLocator + ", version=" + version + "]";
    }
}
