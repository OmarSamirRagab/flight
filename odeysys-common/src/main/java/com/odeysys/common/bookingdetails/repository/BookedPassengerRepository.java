package com.odeysys.common.bookingdetails.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** Read-only lookups of a booking by its reference. */
@Repository
@RequiredArgsConstructor
public class BookedPassengerRepository {

    private final JdbcClient jdbc;

    /** Legacy {@code PassengerDetailsResponseDto}: one passenger of a booking. */
    public record PassengerName(String name, Integer title, Integer type) {}

    public Optional<String> orderId(String bookingRef) {
        return jdbc.sql("""
                        SELECT ORDER_ID FROM TT_TS_FLIGHT_BOOK
                        WHERE FB_BOOKING_REF_NO = ? AND ORDER_ID IS NOT NULL ORDER BY ID LIMIT 1""")
                .param(bookingRef)
                .query(String.class)
                .optional();
    }

    /** Legacy {@code FETCH_PASSENGER_BY_BOOKINGREFNO}. */
    public List<PassengerName> passengerNames(String bookingRef) {
        return jdbc.sql("""
                        SELECT CONCAT(FIRST_NAME, ' ', LAST_NAME), TITLE, PASSENGER_TYPE
                        FROM TT_TS_FB_PASSENGER_DETAIL WHERE FB_BOOKING_REF_NO = ? ORDER BY ID, PASSENGER_NO""")
                .param(bookingRef)
                .query((rs, i) -> new PassengerName(rs.getString(1), rs.getObject(2, Integer.class),
                        rs.getObject(3, Integer.class)))
                .list();
    }
}
