package com.odeysys.common.flight.service;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** Legacy reference ids and dates of a booking, for the packages outside the booking flow. */
public final class BookingIds {

    private BookingIds() {
    }

    /** Legacy {@code getRandomIdForOrder}: {@code yyMMdd} and 6 random letters or digits. */
    public static String randomSuffix(LocalDate today) {
        return HoldBookingService.randomSuffix(today);
    }

    /** Legacy {@code FlightBookingHelper.getPaymentDueDate}. */
    public static LocalDate paymentDueDate(LocalDate travelDate, LocalDateTime now) {
        return HoldBookingWriter.paymentDueDate(travelDate, now);
    }
}
