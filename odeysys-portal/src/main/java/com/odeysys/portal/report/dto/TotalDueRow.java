package com.odeysys.portal.report.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"branchName", "agencyName", "invoiceDate", "invoiceNumber", "customerName",
        "bookingReference", "amountPayable", "currency", "productType", "customerType"})
public record TotalDueRow(String branchName, String agencyName, String invoiceDate, String invoiceNumber,
                          String customerName, String bookingReference, Double amountPayable, String currency,
                          String productType, String customerType) {
}
