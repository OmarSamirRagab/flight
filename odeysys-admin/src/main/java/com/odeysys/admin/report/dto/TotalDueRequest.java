package com.odeysys.admin.report.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.List;

/**
 * The admin total due report search (legacy {@code SearchTotalDueReportsReqDTO}).
 *
 * @param branchIds group ids of the branches
 * @param agencyIds group ids of the agencies; {@link #ALL_AGENCIES} for every agency of the branches; empty for the
 *                  branches' own bookings
 */
public record TotalDueRequest(List<Integer> branchIds, List<Integer> agencyIds,
                              @NotNull @Pattern(regexp = DATE, message = BAD_DATE) String invoiceFromDate,
                              @NotNull @Pattern(regexp = DATE, message = BAD_DATE) String invoiceToDate,
                              String invoiceNumber, String customerName, String bookingReference) {

    public static final int ALL_AGENCIES = -11;
    static final String DATE = "^\\d{4}-\\d{2}-\\d{2}$";
    static final String BAD_DATE = "Invalid date format. Expected yyyy-MM-dd";

    public List<Integer> branches() {
        return branchIds == null ? List.of() : branchIds;
    }

    public List<Integer> agencies() {
        return agencyIds == null ? List.of() : agencyIds;
    }

    public boolean allAgencies() {
        return agencies().contains(ALL_AGENCIES);
    }
}
