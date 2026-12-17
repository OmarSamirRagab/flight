package com.odeysys.gds.amadeus;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * What the connector needs of an Amadeus PNR between its calls.
 *
 * @param travelers in the order of the imported passengers
 * @param segments  air segments in itinerary order
 */
record AmadeusPnr(String locator, List<Traveler> travelers, List<Segment> segments) {

    AmadeusPnr {
        travelers = List.copyOf(travelers);
        segments = List.copyOf(segments);
    }

    /**
     * @param tattoo Amadeus' passenger reference (PT); an infant shares its adult's
     * @param type   ADT, CHD or INF
     */
    record Traveler(String tattoo, String type, String firstName, String lastName) {

        @Override
        public String toString() {
            return "Traveler[" + tattoo + ", " + type + "]";
        }
    }

    /**
     * @param tattoo the segment reference (ST)
     * @param group  the connection the segment belongs to ("2-3"), "" for a flight of its own
     * @param departureTerminal null when Amadeus does not say, as the arrival terminal and the equipment
     */
    record Segment(String tattoo, String group, String carrier, String flightNumber, String origin,
                   String destination, LocalDateTime departure, LocalDateTime arrival, String bookingClass,
                   String cabinClass, String status, String operatingCarrier, String departureTerminal,
                   String arrivalTerminal, int flightMinutes, String equipment) {

        boolean sameFlight(Segment other) {
            return carrier.equals(other.carrier) && flightNumber.equals(other.flightNumber)
                    && origin.equals(other.origin) && destination.equals(other.destination)
                    && departure.equals(other.departure) && bookingClass.equals(other.bookingClass)
                    && status.equals(other.status);
        }
    }

    /** Connected flights are one journey; any other flight is a journey of its own, as legacy. */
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

    /** The same people on the same flights in the same classes and statuses. */
    boolean sameAs(AmadeusPnr other) {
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
        return travelers.stream().map(t -> t.tattoo() + '/' + t.type() + '/' + t.lastName() + '/' + t.firstName())
                .toList();
    }

    @Override
    public String toString() {
        return "AmadeusPnr[" + locator + "]";
    }
}
