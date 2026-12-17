package com.odeysys.admin.report.dto;

import com.odeysys.admin.report.repository.ReportOwners;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.List;

/**
 * The finance report search (legacy {@code FinanceReportRequestDTO}). As in legacy only the owners, the dates and the date
 * type choose the rows: legacy's procedure never read the other filters, which are accepted and ignored.
 *
 * @param agencyIds group ids of the agencies, {@link ReportOwners#ALL_AGENCIES} for every active agency of the branches,
 *                  empty for the branches' own bookings
 * @param dateType  0 filters on the payment time, anything else on the refund time
 */
public record FinanceReportRequest(
        @NotNull List<Integer> branchIds, List<Integer> agencyIds, String email, Integer dateType,
        @NotNull @Pattern(regexp = TotalDueRequest.DATE, message = TotalDueRequest.BAD_DATE) String fromDate,
        @NotNull @Pattern(regexp = TotalDueRequest.DATE, message = TotalDueRequest.BAD_DATE) String toDate,
        String clientName, String phoneNumber,
        @Pattern(regexp = TotalDueRequest.DATE, message = TotalDueRequest.BAD_DATE) String startTripDate,
        @Pattern(regexp = TotalDueRequest.DATE, message = TotalDueRequest.BAD_DATE) String returnTripDate,
        List<Integer> supplierIds, List<Integer> cabinClass, String airlinePNR, String invoiceNo, String bookingRef,
        Integer ticketStatusId, String ticketNumber) {
}
