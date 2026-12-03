package com.odeysys.portal.report.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record BookingReportRequest(String clientName, String phoneNumber, Integer agentId, String email,
                                   @NotNull(message = "fromBookingDate must not be null.") @Pattern(regexp = ReportDates.DATE, message = ReportDates.BAD_DATE) String fromBookingDate,
                                   @NotNull(message = "toBookingDate must not be null.") @Pattern(regexp = ReportDates.DATE, message = ReportDates.BAD_DATE) String toBookingDate,
                                   @Pattern(regexp = ReportDates.DATE, message = ReportDates.BAD_DATE) String startTripDate,
                                   @Pattern(regexp = ReportDates.DATE, message = ReportDates.BAD_DATE) String endTripDate,
                                   String invoiceNo, String bookingRef, String airlinePNR, String ticketNumber,
                                   Integer ticketStatusId) {
}
