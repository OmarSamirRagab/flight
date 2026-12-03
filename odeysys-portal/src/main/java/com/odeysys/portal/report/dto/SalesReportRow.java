package com.odeysys.portal.report.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** The four money/agent fields are only sent to agency admins (legacy NON_NULL). */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"customerName", "paymentDate", "transactionId", "invoiceNumber", "supplierName", "agentName",
        "payableToNdc", "totalMarkup", "salesAmount"})
public record SalesReportRow(String customerName, String paymentDate, String transactionId, String invoiceNumber,
                             String supplierName,
                             @JsonInclude(JsonInclude.Include.NON_NULL) String agentName,
                             @JsonInclude(JsonInclude.Include.NON_NULL) Double payableToNdc,
                             @JsonInclude(JsonInclude.Include.NON_NULL) Double totalMarkup,
                             @JsonInclude(JsonInclude.Include.NON_NULL) Double salesAmount) {
}
