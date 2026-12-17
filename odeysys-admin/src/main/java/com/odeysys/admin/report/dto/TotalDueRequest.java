package com.odeysys.admin.report.dto;

import com.odeysys.admin.report.repository.ReportOwners;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.List;

/**
 * The admin total due report search (legacy {@code SearchTotalDueReportsReqDTO}).
 *
 * @param branchIds group ids of the branches
 * @param agencyIds group ids of the agencies; {@link ReportOwners#ALL_AGENCIES} for every agency of the branches; empty for the
 *                  branches' own bookings
 */
public record TotalDueRequest(List<Integer> branchIds, List<Integer> agencyIds,
                              @NotNull @Pattern(regexp = DATE, message = BAD_DATE) String invoiceFromDate,
                              @NotNull @Pattern(regexp = DATE, message = BAD_DATE) String invoiceToDate,
                              String invoiceNumber, String customerName, String bookingReference) {

    public static final String DATE = "^\\d{4}-\\d{2}-\\d{2}$";
    public static final String BAD_DATE = "Invalid date format. Expected yyyy-MM-dd";
}
