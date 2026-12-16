package com.odeysys.common.flight.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;

/**
 * Duplicate-booking guards of legacy {@code BookingValidationService}: the existing-booking lookup
 * ({@code BookingValidationDaoImpl}, SQL unchanged) and {@code TT_TS_FB_PASSENGER_TRIP_HASH}, whose unique
 * {@code UQ_TRIP_HASH} refuses a second booking of the same passenger on the same flights (and a double click).
 */
@Repository
@RequiredArgsConstructor
public class TripHashRepository {

    private static final String FETCH_BOOKINGS_BY_PASSENGER = "SELECT fb.FB_BOOKING_REF_NO"
            + " FROM TT_TS_FLIGHT_BOOK fb"
            + " INNER JOIN TT_TS_FB_SEGMENT_DETAIL seg ON fb.FB_BOOKING_REF_NO = seg.FB_BOOKING_REF_NO"
            + " INNER JOIN TT_TS_FB_PASSENGER_DETAIL pax ON fb.FB_BOOKING_REF_NO = pax.FB_BOOKING_REF_NO"
            + " INNER JOIN TT_TS_FB_FLIGHTS_LEG_DETAIL leg ON fb.FB_BOOKING_REF_NO = leg.FB_BOOKING_REF_NO AND leg.LEG_ORDER = 1 "
            + " WHERE"
            + " fb.BOOKING_STATUS IN (1, 2, 3, 5, 6, 7, 9)"
            + " AND fb.BOOKING_TYPE <> 2"
            + " AND ( leg.DEPT_DATE > CURDATE() OR ( leg.DEPT_DATE = CURDATE() AND leg.DEPT_TIME > CURTIME() ) ) "
            + " AND pax.FIRST_NAME = ?"
            + " AND pax.LAST_NAME = ?"
            + " AND seg.ORIGIN = ?"
            + " AND seg.DESTINATION = ?";
    private static final String PASSPORT = " AND pax.PASSPORT_NO = ?";
    private static final String PASSPORT_NULL_OR_EMPTY = " AND (pax.PASSPORT_NO is NULL OR pax.PASSPORT_NO = '')";

    private final JdbcClient jdbc;

    /** One journey of the duplicate lookup. */
    public record Journey(String origin, String destination) {
    }

    /** Legacy {@code fetchBookingsByPassenger}: one UNION part per journey. */
    public List<String> findBookingsByPassenger(String firstName, String lastName, String documentNumber,
                                                List<Journey> journeys) {
        StringBuilder sql = new StringBuilder();
        List<Object> params = new ArrayList<>();
        for (int i = 0; i < journeys.size(); i++) {
            params.add(firstName);
            params.add(lastName);
            params.add(journeys.get(i).origin());
            params.add(journeys.get(i).destination());
            if (i > 0) {
                sql.append(" UNION ");
            }
            sql.append(FETCH_BOOKINGS_BY_PASSENGER);
            if (documentNumber == null || documentNumber.isEmpty()) {
                sql.append(PASSPORT_NULL_OR_EMPTY);
            } else {
                sql.append(PASSPORT);
                params.add(documentNumber);
            }
        }
        return jdbc.sql(sql.toString()).params(params).query(String.class).list();
    }

    /** Legacy {@code isBookingByDepartureDateExist}. */
    public boolean legExists(String date, String time, String bookingRef) {
        return !jdbc.sql("""
                        SELECT 1 FROM TT_TS_FB_FLIGHTS_LEG_DETAIL
                        WHERE DEPT_DATE = ? AND DEPT_TIME = ? AND FB_BOOKING_REF_NO = ? LIMIT 1""")
                .params(date, time, bookingRef).query(Integer.class).list().isEmpty();
    }

    /** Throws {@link org.springframework.dao.DuplicateKeyException} on {@code UQ_TRIP_HASH}. */
    public void insert(String bookingRef, int passengerNo, String tripHash) {
        jdbc.sql("INSERT INTO TT_TS_FB_PASSENGER_TRIP_HASH (FB_BOOKING_REF_NO, PASSENGER_NO, TRIP_HASH) VALUES (?, ?, ?)")
                .params(bookingRef, passengerNo, tripHash).update();
    }

    /** Legacy {@code releasePassengerTripHashByBookingRef}. */
    public void release(String bookingRef) {
        jdbc.sql("UPDATE TT_TS_FB_PASSENGER_TRIP_HASH p SET p.TRIP_HASH = NULL WHERE p.FB_BOOKING_REF_NO = ?")
                .param(bookingRef).update();
    }
}
