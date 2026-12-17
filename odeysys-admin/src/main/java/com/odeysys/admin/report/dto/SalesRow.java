package com.odeysys.admin.report.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** One line of the admin sales report (legacy {@code SearchSalesReportsResDTO}). */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"branchName", "agencyName", "customerName", "paymentDate", "txnId", "invoiceNumber", "supplierName",
        "agentName", "payableToNdc", "totalMarkup", "salesAmount"})
public record SalesRow(String branchName, String agencyName, String customerName, String paymentDate, String txnId,
                       String invoiceNumber, String supplierName, String agentName, Double payableToNdc,
                       Double totalMarkup, Double salesAmount) {
}
