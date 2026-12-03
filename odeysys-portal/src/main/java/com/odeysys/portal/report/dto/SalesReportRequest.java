package com.odeysys.portal.report.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record SalesReportRequest(String invoiceNumber, String transactionId, String customerName,
                                 String paymentDate,
                                 @NotNull(message = "invoiceFromDate must not be null.") @Pattern(regexp = ReportDates.DATE, message = ReportDates.BAD_DATE) String invoiceFromDate,
                                 @NotNull(message = "invoiceToDate must not be null.") @Pattern(regexp = ReportDates.DATE, message = ReportDates.BAD_DATE) String invoiceToDate,
                                 Integer agentId) {
}
