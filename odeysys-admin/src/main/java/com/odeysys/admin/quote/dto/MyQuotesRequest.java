package com.odeysys.admin.quote.dto;

import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * The My Quotes search (legacy {@code SearchMyQuotesRequestDTO}).
 *
 * @param agencyId         group id of one agency; null or 0 for every quote of the branch
 * @param dateType         0 filters on the creation day, otherwise on the travel day
 * @param fromDate         MM/dd/yyyy, like {@code toDate}; either may be left out
 * @param quoteStatusValue statuses as text; empty or with "-1" for every status
 */
public record MyQuotesRequest(@NotNull Integer branchId, Integer agencyId, String quotesNo, String name, String companyName,
                              String email, int dateType, String fromDate, String toDate, List<String> quoteStatusValue) {
}
