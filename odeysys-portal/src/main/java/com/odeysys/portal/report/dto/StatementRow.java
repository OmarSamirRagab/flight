package com.odeysys.portal.report.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** Legacy {@code StatementReportResponse}; debit/credit came from getters only, so they are last. */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"id", "branchName", "agencyName", "productName", "dateOfIssue", "passengerName", "pnr",
        "ticketNumber", "transactionStatus", "transactionId", "initiatedBy", "route", "totalPayable", "discount",
        "walletBalance", "airlineCode", "transactionAmountDebit", "transactionAmountCredit"})
public record StatementRow(int id, String branchName, String agencyName, String productName, String dateOfIssue,
                           String passengerName, String pnr, String ticketNumber, String transactionStatus,
                           String transactionId, String initiatedBy, String route, Double totalPayable,
                           double discount, Double walletBalance, String airlineCode, Double transactionAmountDebit,
                           Double transactionAmountCredit) {
}
