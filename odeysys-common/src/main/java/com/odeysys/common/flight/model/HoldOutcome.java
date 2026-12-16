package com.odeysys.common.flight.model;

import java.time.LocalDate;

/**
 * What the supplier call left a hold booking with, ready to be written (legacy {@code handleBookingResponse} /
 * {@code processDBDetailsFlight} decisions).
 *
 * @param bookingStatus      3 on hold, 4 booking failed
 * @param answered           the supplier answered the call (legacy mapped a payment response then)
 * @param pnr                airline PNR, null to keep the stored one
 * @param gdsPnr             service provider (GDS) PNR, null to keep the stored one
 * @param bookingToken       supplier booking token (legacy {@code responseOrderID}), on hold only
 * @param lastTicketingDate  on hold only
 * @param errorCode          failed only: {@code TT_TS_FB_ERROR_DETAILS.BOOKING_ERROR_CODE}
 * @param errorMessage       failed only: the error text
 * @param needsReview        failed without knowing whether the airline holds a PNR (timeout, unreadable answer)
 */
public record HoldOutcome(int bookingStatus, boolean answered, String pnr, String gdsPnr, String bookingToken,
                          LocalDate lastTicketingDate, String errorCode, String errorMessage, boolean needsReview) {

    public static final int ON_HOLD = 3;
    public static final int BOOKING_FAILED = 4;

    public boolean onHold() {
        return bookingStatus == ON_HOLD;
    }
}
