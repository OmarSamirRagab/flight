package com.odeysys.admin.report.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * One PNR sync (legacy {@code SyncPnrReportResponseDto}).
 *
 * @param creationTime when it was synced, as legacy {@code Timestamp.toString()} ("2026-12-17 09:05:11.0")
 * @param userName     first and last name of who synced it
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"orderId", "fbBookingRefNo", "syncCount", "pnr", "creationTime", "pccId", "userName"})
public record SyncPnrRow(String orderId, String fbBookingRefNo, Integer syncCount, String pnr, String creationTime,
                         Integer pccId, String userName) {
}
