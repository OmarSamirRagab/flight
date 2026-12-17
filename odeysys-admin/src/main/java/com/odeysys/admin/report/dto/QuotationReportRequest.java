package com.odeysys.admin.report.dto;

import com.odeysys.admin.report.repository.ReportOwners;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * The admin quotation report search (legacy {@code SearchQuotationReportRequestDTO}).
 *
 * @param agencyIds        group ids of the agencies, {@link ReportOwners#ALL_AGENCIES} for every agency of the branch,
 *                         empty for the branch's own quotes
 * @param dateType         0 filters on the creation day, otherwise on the travel day
 * @param fromDate         MM/dd/yyyy, used with duration 3 (and any duration but 0, 1 and 2)
 * @param duration         0 today, 1 the last 7 days, 2 January of this year (as legacy), 3 from/to dates
 * @param quoteStatusValue statuses as text; empty or with "-1" for every status
 */
public record QuotationReportRequest(@NotNull Integer branchId, List<Integer> agencyIds, String quotesNo, String name,
                                     String companyName, String email, int dateType, String fromDate, String toDate,
                                     Integer quoteStatus, int duration, List<String> quoteStatusValue) {
}
