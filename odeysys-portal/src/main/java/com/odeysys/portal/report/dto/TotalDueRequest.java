package com.odeysys.portal.report.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.List;

public record TotalDueRequest(List<Integer> branchIds, List<String> agencyIds,
                              @NotNull @Pattern(regexp = ReportDates.DATE, message = "Invalid date format. Expected yyyy-MM-dd") String invoiceFromDate,
                              @NotNull @Pattern(regexp = ReportDates.DATE, message = "Invalid date format. Expected yyyy-MM-dd") String invoiceToDate,
                              String invoiceNumber, String customerName, String bookingReference) {
}
