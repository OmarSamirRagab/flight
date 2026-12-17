package com.odeysys.gds.sabre;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * What the connector needs of a Sabre reservation between its calls.
 *
 * @param segments flights in itinerary order, without the surface parts
 * @param quotes   numbers of the stored price quotes
 */
record SabrePnr(String locator, List<Traveler> travelers, List<Segment> segments, List<String> quotes) {

    SabrePnr {
        travelers = List.copyOf(travelers);
        segments = List.copyOf(segments);
        quotes = List.copyOf(quotes);
    }

    /** @param nameNumber Sabre's name field ("01.01"); @param type ADT, CNN or INF */
    record Traveler(String nameNumber, String type, int age, String firstName, String lastName) {

        @Override
        public String toString() {
            return "Traveler[" + nameNumber + ", " + type + "]";
        }
    }

    /**
     * @param sequence     segment number of the itinerary
     * @param group        marriage group: flights sold together; "" for a flight of its own
     * @param operatingFlightNumber null when Sabre does not say
     */
    record Segment(String sequence, String id, String group, String carrier, String flightNumber, String origin,
                   String destination, LocalDateTime departure, LocalDateTime arrival, String bookingClass,
                   String cabinClass, String status, int flightMinutes, String departureTerminal,
                   String arrivalTerminal, String equipment, String operatingCarrier, String operatingFlightNumber) {

        boolean sameFlight(Segment other) {
            return carrier.equals(other.carrier) && flightNumber.equals(other.flightNumber)
                    && origin.equals(other.origin) && destination.equals(other.destination)
                    && departure.equals(other.departure) && bookingClass.equals(other.bookingClass);
        }
    }

    /** Married flights are one journey; any other flight is a journey of its own, as legacy. */
    List<List<Segment>> journeys() {
        List<List<Segment>> journeys = new ArrayList<>();
        for (Segment segment : segments) {
            if (journeys.isEmpty() || segment.group().isEmpty()
                    || !journeys.getLast().getLast().group().equals(segment.group())) {
                journeys.add(new ArrayList<>());
            }
            journeys.getLast().add(segment);
        }
        return journeys;
    }

    int count(String type) {
        return (int) travelers.stream().filter(t -> t.type().equals(type)).count();
    }

    /** The same people on the same flights in the same classes. */
    boolean sameAs(SabrePnr other) {
        if (segments.size() != other.segments.size() || !names().equals(other.names())) {
            return false;
        }
        for (int i = 0; i < segments.size(); i++) {
            if (!segments.get(i).sameFlight(other.segments.get(i))) {
                return false;
            }
        }
        return true;
    }

    private List<String> names() {
        return travelers.stream().map(t -> t.type() + '/' + t.lastName() + '/' + t.firstName()).toList();
    }

    @Override
    public String toString() {
        return "SabrePnr[" + locator + "]";
    }
}
