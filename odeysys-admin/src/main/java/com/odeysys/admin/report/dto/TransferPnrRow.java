package com.odeysys.admin.report.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * One PNR moved between agencies (legacy {@code TransferPnrReportResponseDTO}).
 *
 * @param transferTime when the request last changed, as legacy {@code Timestamp.toString()} ("2026-12-17 10:15:30.0")
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"bookingRef", "pnrNumber", "sourceAgencyCode", "sourceAgencyName", "targetAgencyCode",
        "targetAgencyName", "transferTime", "transferStatus", "createdBy"})
public record TransferPnrRow(String bookingRef, String pnrNumber, String sourceAgencyCode, String sourceAgencyName,
                             String targetAgencyCode, String targetAgencyName, String transferTime, String transferStatus,
                             String createdBy) {
}
