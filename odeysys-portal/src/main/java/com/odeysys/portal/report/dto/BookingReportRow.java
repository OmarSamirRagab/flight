package com.odeysys.portal.report.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"bookingRefNo", "orderId", "invoiceNo", "clientName", "bookingDate", "startDate", "noOfPax",
        "agentName", "status"})
public record BookingReportRow(String bookingRefNo, String orderId, String invoiceNo, String clientName,
                               String bookingDate, String startDate, int noOfPax, String agentName, String status) {
}
