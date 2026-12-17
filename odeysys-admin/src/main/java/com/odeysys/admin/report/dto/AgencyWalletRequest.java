package com.odeysys.admin.report.dto;

import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * The agency wallet report's filter (legacy {@code AgencyWalletReportRequestDto}).
 *
 * @param agencyIds       group ids, -11 for every agency of the branches, none for the branches themselves
 * @param currencyId      the currency the amounts are shown in
 * @param showOutStanding only organizations owing more than their pending top-ups
 */
public record AgencyWalletRequest(@NotNull List<Integer> branchIds, List<Integer> agencyIds, @NotNull Integer currencyId,
                                  boolean showOutStanding) {
}
