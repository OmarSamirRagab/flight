package com.odeysys.admin.report.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** The sync PNR report search (legacy {@code SyncPnrReportRequestDto}): syncs between the two days, inclusive. */
public record SyncPnrRequest(
        @NotNull @Pattern(regexp = TotalDueRequest.DATE, message = TotalDueRequest.BAD_DATE) String fromDate,
        @NotNull @Pattern(regexp = TotalDueRequest.DATE, message = TotalDueRequest.BAD_DATE) String toDate,
        String orderId, String bookingReference) {
}
