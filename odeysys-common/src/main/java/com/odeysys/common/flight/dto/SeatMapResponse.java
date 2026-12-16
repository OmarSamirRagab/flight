package com.odeysys.common.flight.dto;

import java.util.List;

/** {@code POST /v2/booking/seat-map} (legacy {@code RetrieveSeatMapResponseApiDto} and {@code dto/ssr/seatMap}). */
public record SeatMapResponse(String currency, List<Passenger> passengers, List<Segment> segments, String offerId,
                              String responseId, List<String> seatMapRules) {

    /** @param passengerId the supplier's passenger key, "-1" when it did not name him; @param type 0 adult, 1 child, 2 infant */
    public record Passenger(String passengerId, int type, Name name) {
    }

    public record Name(String firstName, String lastName) {
    }

    public record Segment(String segmentId, String origin, String destination, String departureDateTime,
                          String arrivalDateTime, String departureTerminal, String arrivalTerminal, String flightTime,
                          String operatingCarrierCode, String operatingFlightNumber, String marketingCarrierCode,
                          String marketingFlightNumber, String equipment, CabinLayout cabinLayout) {
    }

    public record CabinLayout(List<Deck> decks) {
    }

    /** @param deck {@code MAIN}, {@code UPPER} or {@code UNKNOWN} */
    public record Deck(String deck, List<Zone> zones) {
    }

    public record Zone(String zoneId, Integer rowCount, Integer columnCount, String cabinClass, List<Column> columns,
                       List<Row> rows) {
    }

    /** @param zoneType {@code SEAT} or {@code AISLE} */
    public record Column(Integer columnId, String label, String zoneType) {
    }

    public record Row(Integer rowNumber, List<Cell> cells) {
    }

    /**
     * @param cellCategory     {@code Seat} or {@code Aisle}
     * @param cellAvailability {@code AvailableFree}, {@code AvailablePaid}, {@code Occupied}, {@code Blocked} or
     *                         {@code AvailableAferReservation} (legacy spelling)
     */
    public record Cell(String cellCategory, String cellId, String cellCode, String column, String cellAvailability,
                       List<String> cellCharacteristics, List<SeatOffer> passengerSeatOffers) {
    }

    public record SeatOffer(String passengerId, boolean eligible, double price, String signature, long expiresAt) {
    }
}
