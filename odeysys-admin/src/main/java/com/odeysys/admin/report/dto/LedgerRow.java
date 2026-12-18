package com.odeysys.admin.report.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.math.BigDecimal;
import java.util.List;

/**
 * One line of the AR ledger (legacy {@code LedgerReportResponseDto}).
 *
 * @param creationTime   "yyyy-MM-dd HH:mm:ss" as the procedure gives it; null (or "") on the "Start Balance" line
 * @param runningBalance the balance after this line: debits (refunds, top-ups) add, credits (bookings) subtract
 * @param passengers     the passengers' names, split on "-" as legacy
 * @param tickets        the ticket numbers, split on "-" as legacy
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"creationTime", "organizationId", "organizationName", "spPnr", "airlinePnr", "bookingReference",
        "supplierName", "iataName", "orderId", "type", "creditAmount", "debitAmount", "runningBalance", "currency",
        "passengers", "tickets"})
public record LedgerRow(String creationTime, String organizationId, String organizationName, String spPnr,
                        String airlinePnr, String bookingReference, String supplierName, String iataName, String orderId,
                        String type, BigDecimal creditAmount, BigDecimal debitAmount, BigDecimal runningBalance,
                        String currency, List<String> passengers, List<String> tickets) {
}
