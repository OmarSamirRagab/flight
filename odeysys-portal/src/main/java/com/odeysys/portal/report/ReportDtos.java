package com.odeysys.portal.report;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.List;

/** Report request/response bodies; JSON identical to the legacy DTOs in {@code v2.reports}. */
public final class ReportDtos {

    private ReportDtos() {
    }

    static final String DATE = "^\\d{4}-\\d{2}-\\d{2}$";
    static final String BAD_DATE = "Invalid date format. Expected yyyy-MM-dd.";

    // ---------------------------------------------------------------- booking report

    public record BookingReportRequest(String clientName, String phoneNumber, Integer agentId, String email,
                                       @NotNull(message = "fromBookingDate must not be null.") @Pattern(regexp = DATE, message = BAD_DATE) String fromBookingDate,
                                       @NotNull(message = "toBookingDate must not be null.") @Pattern(regexp = DATE, message = BAD_DATE) String toBookingDate,
                                       @Pattern(regexp = DATE, message = BAD_DATE) String startTripDate,
                                       @Pattern(regexp = DATE, message = BAD_DATE) String endTripDate,
                                       String invoiceNo, String bookingRef, String airlinePNR, String ticketNumber,
                                       Integer ticketStatusId) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"bookingRefNo", "orderId", "invoiceNo", "clientName", "bookingDate", "startDate", "noOfPax",
            "agentName", "status"})
    public record BookingReportRow(String bookingRefNo, String orderId, String invoiceNo, String clientName,
                                   String bookingDate, String startDate, int noOfPax, String agentName, String status) {
    }

    // ---------------------------------------------------------------- sales report

    public record SalesReportRequest(String invoiceNumber, String transactionId, String customerName,
                                     String paymentDate,
                                     @NotNull(message = "invoiceFromDate must not be null.") @Pattern(regexp = DATE, message = BAD_DATE) String invoiceFromDate,
                                     @NotNull(message = "invoiceToDate must not be null.") @Pattern(regexp = DATE, message = BAD_DATE) String invoiceToDate,
                                     Integer agentId) {
    }

    /** The four money/agent fields are only sent to agency admins (legacy NON_NULL). */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"customerName", "paymentDate", "transactionId", "invoiceNumber", "supplierName", "agentName",
            "payableToNdc", "totalMarkup", "salesAmount"})
    public record SalesReportRow(String customerName, String paymentDate, String transactionId, String invoiceNumber,
                                 String supplierName,
                                 @JsonInclude(JsonInclude.Include.NON_NULL) String agentName,
                                 @JsonInclude(JsonInclude.Include.NON_NULL) Double payableToNdc,
                                 @JsonInclude(JsonInclude.Include.NON_NULL) Double totalMarkup,
                                 @JsonInclude(JsonInclude.Include.NON_NULL) Double salesAmount) {
    }

    /** Legacy {@code CustomPaginatedResponse}: the page plus the sum of its sales amounts. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"payload", "total", "totalAmount"})
    public record SalesPage(List<SalesReportRow> payload, long total, Double totalAmount) {
    }

    // ---------------------------------------------------------------- statement report

    public record StatementReportRequest(String passengerName, String bookingRef,
                                         @NotNull(message = "invoiceFromDate must not be null.") @Pattern(regexp = DATE, message = BAD_DATE) String invoiceFromDate,
                                         @NotNull(message = "invoiceToDate must not be null.") @Pattern(regexp = DATE, message = BAD_DATE) String invoiceToDate,
                                         Integer agentId) {
    }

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

    /** Legacy {@code CustomDatePaginatedResponse}: the page plus when the statement table was last rebuilt. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"payload", "total", "lastModTime"})
    public record StatementPage(List<StatementRow> payload, long total, String lastModTime) {
    }

    // ---------------------------------------------------------------- total due report

    public record TotalDueRequest(List<Integer> branchIds, List<String> agencyIds,
                                  @NotNull @Pattern(regexp = DATE, message = "Invalid date format. Expected yyyy-MM-dd") String invoiceFromDate,
                                  @NotNull @Pattern(regexp = DATE, message = "Invalid date format. Expected yyyy-MM-dd") String invoiceToDate,
                                  String invoiceNumber, String customerName, String bookingReference) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"branchName", "agencyName", "invoiceDate", "invoiceNumber", "customerName",
            "bookingReference", "amountPayable", "currency", "productType", "customerType"})
    public record TotalDueRow(String branchName, String agencyName, String invoiceDate, String invoiceNumber,
                              String customerName, String bookingReference, Double amountPayable, String currency,
                              String productType, String customerType) {
    }
}
