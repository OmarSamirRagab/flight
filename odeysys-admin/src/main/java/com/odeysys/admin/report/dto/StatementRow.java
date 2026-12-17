package com.odeysys.admin.report.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** One line of the admin statement report (legacy {@code SearchStatementReportResDTO}). */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"branchName", "agencyName", "orgId", "productName", "passengerName", "bookingDate", "airlinePnr",
        "ticketNumber", "transactionStatus", "transactionId", "initiatedBy", "route", "totalPayable", "discount",
        "transactionAmountDebit", "transactionAmountCredit", "walletBalance", "airlineCode"})
public record StatementRow(String branchName, String agencyName, String orgId, String productName, String passengerName,
                           String bookingDate, String airlinePnr, String ticketNumber, String transactionStatus,
                           String transactionId, String initiatedBy, String route, Double totalPayable, Double discount,
                           Double transactionAmountDebit, Double transactionAmountCredit, Double walletBalance,
                           String airlineCode) {
}
