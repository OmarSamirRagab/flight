package com.odeysys.common.bookingdetails.dto;

/**
 * Legacy {@code BookingDetailsTimeLimitResponseDto}; nulls are written, the page shows "N/A".
 *
 * @param vendorTimeLimit every general remark of the PNR, one per line
 */
public record TimeLimitResponse(String latestTicketingTime, String trueLastDateToTicket, String vendorTimeLimit) {

    public static final TimeLimitResponse NONE = new TimeLimitResponse(null, null, null);
}
