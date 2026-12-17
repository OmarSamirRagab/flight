package com.odeysys.common.bookingpayment.model;

import com.odeysys.common.flight.service.HoldBookingWriter;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * The saved order and flight booking being paid.
 *
 * @param openStatus   {@code TT_TS_FLIGHT_BOOK.BOOKING_STATUS} it must still have to be booked: 0 for a new booking, 3
 *                     for a hold being paid. A booking that left it is never sent to the supplier (double payment).
 * @param credentialId supplier credential, the ticketing PCC when none is stored
 */
public record BookingTarget(long orderPk, long flightBookId, String orderId, String bookingRef, BigDecimal orderTotal,
                            LocalDate firstTravelDate, int userId, int openStatus, int credentialId) {

    public static final int NOT_BOOKED = 0;
    public static final int ON_HOLD = 3;

    /** A booking just saved by {@link HoldBookingWriter#saveNew}. */
    public static BookingTarget created(HoldBookingWriter.SavedHold saved, int credentialId) {
        return new BookingTarget(saved.orderPk(), saved.flightBookId(), saved.orderId(), saved.bookingRef(),
                saved.orderTotal(), saved.firstTravelDate(), saved.userId(), NOT_BOOKED, credentialId);
    }
}
