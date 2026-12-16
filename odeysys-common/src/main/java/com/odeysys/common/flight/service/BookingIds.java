package com.odeysys.common.flight.service;

import java.time.LocalDate;

/** Legacy random reference ids, for the packages outside the booking flow. */
public final class BookingIds {

    private BookingIds() {
    }

    /** Legacy {@code getRandomIdForOrder}: {@code yyMMdd} and 6 random letters or digits. */
    public static String randomSuffix(LocalDate today) {
        return HoldBookingService.randomSuffix(today);
    }
}
