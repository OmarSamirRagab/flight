package com.odeysys.admin.report.dto;

import com.odeysys.admin.report.repository.ReportOwners;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.List;

/**
 * The admin statement report search (legacy {@code SearchStatementReportReqDTO}).
 *
 * @param branchIds group ids of the branches
 * @param agencyIds group ids of the agencies; {@link ReportOwners#ALL_AGENCIES} for every agency of the branches; empty
 *                  for the branches' own statement
 */
public record StatementRequest(@NotNull List<Integer> branchIds, List<Integer> agencyIds,
                               @NotNull @Pattern(regexp = TotalDueRequest.DATE, message = TotalDueRequest.BAD_DATE) String invoiceFromDate,
                               @NotNull @Pattern(regexp = TotalDueRequest.DATE, message = TotalDueRequest.BAD_DATE) String invoiceToDate) {
}
