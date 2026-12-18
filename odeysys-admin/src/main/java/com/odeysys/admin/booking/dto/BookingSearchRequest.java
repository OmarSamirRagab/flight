package com.odeysys.admin.booking.dto;

import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * The search booking form; legacy {@code BookingSearchDTO}. Every text is optional.
 *
 * @param paymentStatus {@code PAYMENT_STATUS} of one of the order's transactions
 * @param bookingStatus {@code AGENT_BOOKING_STATUS} of one of the order's bookings
 * @param branchId      group id of the branch; not used with a PNR, booking reference, ticket or order id
 * @param agencyIds     group ids of agencies; none or -11 for every order of the branch, its own ones too
 * @param startDate     MM/dd/yyyy, like {@code endDate}; less than a year apart
 * @param airlinePNR    the airline's or the supplier's PNR
 */
public record BookingSearchRequest(
        Integer paymentStatus, Integer bookingStatus, String refundId, String paxFirstName, String paxLastName,
        String clientName, String clientEmail, String invoiceNo, Integer branchId, List<Integer> agencyIds,
        @NotNull String startDate, @NotNull String endDate, String airlinePNR, String bookingRef, String ticketNo,
        String orderId) {
}
