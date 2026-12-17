package com.odeysys.admin.report.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** One line of the total due report (legacy {@code SearchTotalDueReportsResDTO}). */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"branchName", "agencyName", "invoiceDate", "invoiceNumber", "customerName",
        "bookingReference", "amountPayable", "currency", "productType", "customerType"})
public record TotalDueRow(String branchName, String agencyName, String invoiceDate, String invoiceNumber,
                          String customerName, String bookingReference, Double amountPayable, String currency,
                          String productType, String customerType) {
}
