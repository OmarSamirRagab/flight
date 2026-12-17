package com.odeysys.admin.report.dto;

import com.odeysys.admin.report.repository.ReportOwners;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.List;

/**
 * The transfer PNR report search (legacy {@code TransferPnrReportRequestDTO}, whose checks legacy never ran).
 *
 * @param agencyIds group ids of the agencies, {@link ReportOwners#ALL_AGENCIES} or empty for every agency of the branches
 * @param fromDate  dd-MM-yyyy, day of the transfer request
 */
public record TransferPnrRequest(@NotNull List<Integer> branchIds, List<Integer> agencyIds,
                                 @NotNull @Pattern(regexp = DAY, message = BAD_DAY) String fromDate,
                                 @NotNull @Pattern(regexp = DAY, message = BAD_DAY) String toDate) {

    public static final String DAY = "^\\d{2}-\\d{2}-\\d{4}$";
    public static final String BAD_DAY = "Invalid date format. Expected dd-MM-yyyy";
}
