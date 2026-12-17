package com.odeysys.admin.report.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * One released PNR (legacy {@code SearchReleasedPnrDTO}).
 *
 * @param agencyName   "" for a branch's own booking
 * @param releasedTime legacy {@code Timestamp.toString()}, such as "2026-12-17 14:03:22.0"
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"userName", "orderId", "fbBookingRef", "supplierName", "supplierPNR", "branchName", "agencyName",
        "serviceType", "releasedTime"})
public record ReleasedPnrRow(String userName, String orderId, String fbBookingRef, String supplierName, String supplierPNR,
                             String branchName, String agencyName, String serviceType, String releasedTime) {
}
