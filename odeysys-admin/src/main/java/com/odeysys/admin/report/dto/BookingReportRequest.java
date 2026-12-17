package com.odeysys.admin.report.dto;

import com.odeysys.admin.report.repository.ReportOwners;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.List;

/**
 * The admin booking report search (legacy {@code BookingReportRequestDTO}).
 *
 * @param agencyIds      group ids of the agencies; {@link ReportOwners#ALL_AGENCIES} for every agency of the branches;
 *                       empty for the branches' own bookings
 * @param startTripDate  a day of travel (yyyy-MM-dd)
 * @param endTripDate    also a day of travel, as legacy
 * @param ticketStatusId a booking status code
 */
public record BookingReportRequest(@NotNull List<Integer> branchIds, List<Integer> agencyIds,
                                   @NotNull @Pattern(regexp = TotalDueRequest.DATE, message = TotalDueRequest.BAD_DATE) String fromBookingDate,
                                   @NotNull @Pattern(regexp = TotalDueRequest.DATE, message = TotalDueRequest.BAD_DATE) String toBookingDate,
                                   String email, String clientName, String phoneNumber, String startTripDate,
                                   String endTripDate, String invoiceNo, String bookingRef, String airlinePNR,
                                   String ticketNumber, String ticketStatusId) {
}
