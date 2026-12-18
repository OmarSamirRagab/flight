package com.odeysys.admin.report.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * The AR ledger filter (legacy {@code LedgerReportRequestDto}).
 *
 * @param branchId a branch's group id, or -11 for every organization
 * @param agencyId an agency's group id, -11 for every agency of the branch, or null for the branch's own ledger
 */
public record LedgerRequest(@NotNull(message = "branchId must not be null.") Integer branchId, Integer agencyId,
                            @NotNull(message = "invoiceFromDate must not be null.")
                            @Pattern(regexp = TotalDueRequest.DATE, message = BAD_DATE) String invoiceFromDate,
                            @NotNull(message = "invoiceToDate must not be null.")
                            @Pattern(regexp = TotalDueRequest.DATE, message = BAD_DATE) String invoiceToDate) {

    public static final String BAD_DATE = "Invalid date format. Expected yyyy-MM-dd.";
}
