package com.odeysys.common.flight.model;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Every row a hold booking writes before the supplier is called, as column name to value, computed from the
 * server-side confirmed offer exactly as legacy {@code FlightBookingHelper.processFlightDetails*} and
 * {@code processAgentDetail} filled their Hibernate entities (every mapped column, nulls included). The generated keys
 * ({@code ID} of the order and of the flight book) are added when the rows are inserted.
 *
 * @param extras              the chosen baggage, meals, seats and bundles; @param extrasTotal what they cost
 * @param passengerTravellers per passenger (same order), the traveller profile saved for it
 * @param tripHashes          per passenger (same order), the {@code TT_TS_FB_PASSENGER_TRIP_HASH.TRIP_HASH}
 * @param journeys            the journeys the duplicate-booking check looks for
 * @param taxBreakup          {@code TT_TS_FB_TAX_FEE_BREAKUP_JSON} entries, empty when the offer has no tax lines
 */
public record HoldBookingRows(
        String orderId,
        String bookingRef,
        Map<String, Object> order,
        Map<String, Object> productRef,
        Map<String, Object> customer,
        Map<String, Object> book,
        List<Map<String, Object>> segments,
        List<Map<String, Object>> passengers,
        List<Map<String, Object>> paxSegments,
        List<Map<String, Object>> legs,
        Map<String, Object> invoice,
        List<Map<String, Object>> taxBreakup,
        List<Traveller> passengerTravellers,
        List<String> tripHashes,
        List<JourneyKey> journeys,
        List<PassengerKey> passengerKeys,
        List<ExtraRow> extras,
        BigDecimal extrasTotal) {

    /** A {@code TT_TS_FB_PASSENGER_SSR} row; its code goes to {@code TT_TS_FB_PASSENGER_SSR_CODE}, as legacy. */
    public record ExtraRow(Map<String, Object> columns, String code) {
    }

    /** Legacy {@code JourneyCriteria}: first leg departure as {@code yyyy-MM-dd} / {@code HH:mm:ss}. */
    public record JourneyKey(String origin, String destination, String date, String time) {
    }

    /** Legacy {@code PassengerInfo}: document number is the document id, any type. */
    public record PassengerKey(String firstName, String lastName, String documentNumber) {
    }

    /**
     * What legacy {@code checkSaveTravellerDetail} kept of a passenger in {@code TT_TS_PAX}; {@code documentType} 1
     * passport, 2 iqama, 3 national id.
     */
    public record Traveller(Integer title, String firstName, String lastName, Integer gender, java.time.LocalDate dob,
                            String email, String phoneCode, String phone, String nationalityCode,
                            Integer documentType, String documentId, java.time.LocalDate documentExpiry) {
    }
}
