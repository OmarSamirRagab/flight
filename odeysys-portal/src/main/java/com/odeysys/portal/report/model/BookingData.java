package com.odeysys.portal.report.model;

import com.odeysys.portal.report.dto.BookingReportRow;

import java.sql.Timestamp;

/** Booking report row with the extra columns the spreadsheet shows. */
public record BookingData(BookingReportRow row, String customerType, Timestamp bookingTime, Timestamp tripStart) {
}
