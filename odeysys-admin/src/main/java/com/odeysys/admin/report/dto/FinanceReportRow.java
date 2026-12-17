package com.odeysys.admin.report.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * One passenger of the finance report (legacy {@code FinanceReportResponseDTO}).
 *
 * @param bookingDate         time of the payment, as legacy {@code Timestamp.toString()} ("2026-12-01 10:22:33.0")
 * @param startDate           yyyy-MM-dd of the first flight
 * @param status              S booked, C cancelled, V void, R refund, E reissue, else ""
 * @param refundDate          always "", as legacy
 * @param supplierPaymentMode "null" when unknown, as legacy
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"branchName", "agencyName", "bookingRefNo", "invoiceNo", "clientName", "bookingDate", "startDate",
        "noOfPax", "agentName", "status", "productType", "clientType", "refundDate", "agencyCode", "supplierPaymentMode",
        "refundMode"})
public record FinanceReportRow(String branchName, String agencyName, String bookingRefNo, String invoiceNo,
                               String clientName, String bookingDate, String startDate, Integer noOfPax, String agentName,
                               String status, Integer productType, Integer clientType, String refundDate, String agencyCode,
                               String supplierPaymentMode, String refundMode) {
}
