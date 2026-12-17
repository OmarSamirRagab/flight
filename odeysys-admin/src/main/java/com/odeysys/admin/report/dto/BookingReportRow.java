package com.odeysys.admin.report.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** One line of the admin booking report (legacy {@code BookingReportResponseDTO}); product type 0 is flight, client type 1 retail. */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"branchName", "agencyName", "bookingRefNo", "invoiceNo", "clientName", "bookingDate", "startDate",
        "noOfPax", "agentName", "status", "productType", "clientType", "orderId"})
public record BookingReportRow(String branchName, String agencyName, String bookingRefNo, String invoiceNo,
                               String clientName, String bookingDate, String startDate, Integer noOfPax, String agentName,
                               String status, Integer productType, Integer clientType, String orderId) {
}
