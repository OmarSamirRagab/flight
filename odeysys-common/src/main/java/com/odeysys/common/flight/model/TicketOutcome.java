package com.odeysys.common.flight.model;

import java.util.List;

/**
 * What a supplier ticketing call (book, pay after hold, reissue) left behind.
 *
 * @param pnr          airline PNR, null to keep the stored one
 * @param gdsPnr       service provider PNR, null to keep the stored one
 * @param bookingToken supplier booking token (legacy {@code responseOrderID})
 * @param errorCode    failed or unknown only: {@code TT_TS_FB_ERROR_DETAILS.BOOKING_ERROR_CODE}
 * @param message      failed or unknown only: the reason
 */
public record TicketOutcome(Status status, String pnr, String gdsPnr, String bookingToken, List<Ticket> tickets,
                            String errorCode, String message) {

    public enum Status {
        /** The supplier booked and ticketed. */
        BOOKED,
        /** Nothing was booked: the supplier refused, or the call never reached it. */
        FAILED,
        /** It is not known whether a ticket exists (timeout, unreadable answer): staff must check the airline. */
        UNKNOWN
    }

    /** @param passengerNo {@code TT_TS_FB_PASSENGER_DETAIL.PASSENGER_NO} */
    public record Ticket(int passengerNo, String number, String carrierCode) {
    }

    public TicketOutcome {
        tickets = tickets == null ? List.of() : List.copyOf(tickets);
    }

    public static TicketOutcome booked(String pnr, String gdsPnr, String bookingToken, List<Ticket> tickets) {
        return new TicketOutcome(Status.BOOKED, pnr, gdsPnr, bookingToken, tickets, null, null);
    }

    public static TicketOutcome failed(String errorCode, String message) {
        return new TicketOutcome(Status.FAILED, null, null, null, List.of(), errorCode, message);
    }

    public static TicketOutcome unknown(String errorCode, String message) {
        return new TicketOutcome(Status.UNKNOWN, null, null, null, List.of(), errorCode, message);
    }

    public boolean booked() {
        return status == Status.BOOKED;
    }
}
