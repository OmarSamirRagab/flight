package com.odeysys.portal.booking.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * One passenger of {@code POST /v2/booking/add-pax} (legacy request {@code Passenger}). {@code dob} and the document
 * expiration date are {@code yyyy-MM-dd} ("" counts as none). {@code selectedPassengerId}, {@code frequentFlyer},
 * {@code ticketNumber} and {@code flightServiceQuote} are accepted but not sent to the NDC service (legacy did not send
 * them either).
 *
 * @param passengerType 1 adult, 2 child, 3 infant
 * @param title         0 Mr, 1 Ms, 2 Mrs, 3 Miss, 4 Mstr, 5 Infant
 * @param assignedTo    an infant's adult, by that adult's {@code sequence}
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PassengerData(
        Integer sequence,
        Integer passengerType,
        Integer title,
        PassengerName name,
        boolean leadPassenger,
        String dob,
        String email,
        PassengerPhone phone,
        PassengerDocument document,
        String nationality,
        String selectedPassengerId,
        Integer assignedTo,
        FrequentFlyer frequentFlyer,
        String ticketNumber,
        Object flightServiceQuote) {
}
