package com.odeysys.admin.report.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.List;

/**
 * The PNR import history filter (legacy {@code PnrImportHistoryReq}).
 *
 * @param agencyIds group ids; -11 for every active agency of the branches; none for the branches' own imports
 */
public record PnrHistoryRequest(@NotNull List<Integer> branchIds, List<Integer> agencyIds,
                                @NotNull @Pattern(regexp = TotalDueRequest.DATE, message = TotalDueRequest.BAD_DATE)
                                String invoiceFromDate,
                                @NotNull @Pattern(regexp = TotalDueRequest.DATE, message = TotalDueRequest.BAD_DATE)
                                String invoiceToDate) {
}
