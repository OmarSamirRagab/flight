package com.odeysys.common.flight.model;

import java.time.LocalDate;

/**
 * One passenger as the agent entered it on the passenger page (legacy request {@code Passenger} of
 * {@code AddPaxToBookRequestDto}), codes as the frontend sends them.
 *
 * @param passengerType 1 adult, 2 child, 3 infant (legacy {@code TypePassenger})
 * @param title         legacy {@code TypeTitle} code: 0 Mr, 1 Ms, 2 Mrs, 3 Miss, 4 Mstr, 5 Infant
 * @param assignedTo    an infant's adult, by that adult's {@code sequence}
 * @param phoneNumber   digits as legacy kept them (a {@code long}, so without leading zeros)
 */
public record PassengerInput(Integer sequence, Integer passengerType, Integer title, Integer assignedTo,
                             String firstName, String lastName, LocalDate dob, String email, String phoneCode,
                             String phoneNumber, Document document, String nationality) {

    /** @param type legacy {@code TypeDocument} code: 1 passport, 2 iqama, 3 national id */
    public record Document(Integer type, String id, LocalDate expirationDate) {
    }
}
