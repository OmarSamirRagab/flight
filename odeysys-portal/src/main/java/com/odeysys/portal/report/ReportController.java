package com.odeysys.portal.report;

import com.odeysys.common.web.PaginatedResponse;
import com.odeysys.portal.auth.session.AgentRoles;
import com.odeysys.portal.auth.session.PortalSessionUser;
import com.odeysys.portal.report.ReportDtos.BookingReportRequest;
import com.odeysys.portal.report.ReportDtos.BookingReportRow;
import com.odeysys.portal.report.ReportDtos.SalesPage;
import com.odeysys.portal.report.ReportDtos.SalesReportRequest;
import com.odeysys.portal.report.ReportDtos.StatementPage;
import com.odeysys.portal.report.ReportDtos.StatementReportRequest;
import com.odeysys.portal.report.ReportDtos.TotalDueRequest;
import com.odeysys.portal.report.ReportDtos.TotalDueRow;
import com.odeysys.portal.report.ReportService.Paging;
import com.odeysys.portal.report.excel.LegacyXls;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Agent reports and their spreadsheets; same paths as legacy {@code ReportsControllerV2} /
 * {@code ReportsControllerPortalV2}. Spreadsheets reproduce the legacy layout (sheet, title, headers, totals). Unlike
 * legacy, an empty result gives a spreadsheet with just the headers instead of a server error, and the booking
 * report's "Booking Date" column is filled (legacy always left it empty).
 */
@RestController
@RequestMapping("/v2/reports")
@RequiredArgsConstructor
public class ReportController {

    private final ReportService service;

    // ---------------------------------------------------------------- booking

    @PostMapping("/booking-report")
    public PaginatedResponse<BookingReportRow> bookingReport(@AuthenticationPrincipal PortalSessionUser user,
                                                             @RequestBody @Valid BookingReportRequest request,
                                                             @RequestParam(required = false) Integer page,
                                                             @RequestParam(required = false) Integer size) {
        int pageNo = page == null || page < 1 ? 1 : page;
        int pageSize = size == null || size <= 0 ? 10 : size;
        return service.bookingReport(user, request, new Paging(pageNo, pageSize));
    }

    @PostMapping("/download-booking-report-excel")
    public void bookingReportExcel(@AuthenticationPrincipal PortalSessionUser user,
                                   @RequestBody @Valid BookingReportRequest request, HttpServletResponse response) {
        LegacyXls xls = new LegacyXls("Booking Report", 20)
                .title("Booking Report For Flight", 13, 1)
                .header(List.of("S.No", "Booking Ref No", "Invoice No", "Client/ Passenger Name", "Booking Date",
                        "Client Type", "Trip Start Date", "No of Pax", "Agent Name", "Status", "Product Type",
                        "Agency Name", "Branch Name"));
        int n = 1;
        for (ReportService.BookingData data : service.bookingReportAll(user, request)) {
            BookingReportRow row = data.row();
            xls.row(Arrays.asList(n++, row.bookingRefNo(), row.invoiceNo(), row.clientName(), isoDay(data.bookingTime()),
                    "0".equals(data.customerType()) ? "Retail" : "Corporate", isoDay(data.tripStart()), row.noOfPax(),
                    row.agentName(), row.status(), "Flight", user.getAgencyName(), user.getBranchName()));
        }
        xls.writeTo(response, "Booking_Report.xls");
    }

    // ---------------------------------------------------------------- sales

    @PostMapping("/sales-report")
    public SalesPage salesReport(@AuthenticationPrincipal PortalSessionUser user,
                                 @RequestBody @Valid SalesReportRequest request,
                                 @RequestParam(required = false) Integer page,
                                 @RequestParam(required = false) Integer size) {
        return service.salesReport(user, request, new Paging(page == null ? 1 : page, size == null ? 10 : size));
    }

    @PostMapping("/download-sales-report-excel")
    public void salesReportExcel(@AuthenticationPrincipal PortalSessionUser user,
                                 @RequestBody @Valid SalesReportRequest request, HttpServletResponse response) {
        boolean admin = !AgentRoles.isPlainAgent(user);
        List<String> headers = new ArrayList<>(List.of("Sr.NO.", "Customer Name", "Date of Txn", "TXN Number",
                "Supplier", "Product Type", "Invoice Number", "Agency Name", "Branch Name"));
        if (admin) {
            headers.addAll(List.of("Agent Name", "Payable To NDC ", "Total Markup", "Sales Amount", "Currency"));
        }
        LegacyXls xls = new LegacyXls("Sales Report", 18).title(" Sales Report ", 14, 3).header(headers);
        int n = 1;
        double total = 0;
        for (ReportService.SalesData data : service.salesReportAll(user, request)) {
            List<Object> cells = new ArrayList<>(Arrays.asList(n++, data.row().customerName(),
                    data.paymentTime() == null ? null : String.valueOf(data.paymentTime()).substring(0, 11),
                    data.row().transactionId(), data.row().supplierName(), "Flight", data.row().invoiceNumber(),
                    user.getAgencyName(), user.getBranchName()));
            if (admin) {
                cells.addAll(Arrays.asList(data.row().agentName(), money(data.payable()), money(data.markup()),
                        money(data.sales()), data.currency()));
            }
            xls.row(cells);
            total += data.sales();
        }
        if (admin) {
            xls.totals(14, 11, "TotalAmount", money(total));
        }
        xls.writeTo(response, "Sales_Report.xls");
    }

    // ---------------------------------------------------------------- statement

    @PostMapping("/statement-report")
    public StatementPage statementReport(@AuthenticationPrincipal PortalSessionUser user,
                                         @RequestBody @Valid StatementReportRequest request,
                                         @RequestParam(required = false) Integer page,
                                         @RequestParam(required = false) Integer size) {
        return service.statementReport(user, request, new Paging(page == null ? 0 : page, size == null ? 0 : size));
    }

    @PostMapping("/download-statement-report-excel")
    public void statementReportExcel(@AuthenticationPrincipal PortalSessionUser user,
                                     @RequestBody @Valid StatementReportRequest request, HttpServletResponse response) {
        LegacyXls xls = new LegacyXls("Statement Report", 18).title(" Statement Report ", 14, 3)
                .header(List.of("Sr.No.", "Branch Name", "Agency Name", "Organization Code", "Product Name",
                        "Date of issue", "Passenger Name / Room No.", "Pnr Number", "Ticket Number",
                        "Transaction Status", "Transaction ID", "Initiated By", "Route", "Total Payable", "Discount",
                        "Transaction Amount Debit", "Transaction Amount Credit", "Wallet Balance", "Airline Code"));
        int n = 1;
        for (ReportService.StatementData data : service.statementReportAll(user, request)) {
            var row = data.row();
            xls.row(Arrays.asList(String.valueOf(n++), row.branchName(), row.agencyName(), null, row.productName(),
                    row.dateOfIssue(), row.passengerName(), row.pnr(), row.ticketNumber(), row.transactionStatus(),
                    row.transactionId(), row.initiatedBy(), row.route(),
                    row.totalPayable() == null ? null : String.valueOf(row.totalPayable()), row.discount(),
                    row.transactionAmountDebit() == null ? 0 : row.transactionAmountDebit(),
                    row.transactionAmountCredit() == null ? 0 : row.transactionAmountCredit(),
                    row.walletBalance() == null ? "0" : String.valueOf(row.walletBalance()), row.airlineCode()));
        }
        xls.writeTo(response, "Statement_Report.xls");
    }

    // ---------------------------------------------------------------- total due

    @PostMapping("/total-due-report")
    public PaginatedResponse<TotalDueRow> totalDueReport(@AuthenticationPrincipal PortalSessionUser user,
                                                         @RequestBody @Valid TotalDueRequest request,
                                                         @RequestParam(required = false) Integer page,
                                                         @RequestParam(required = false) Integer size) {
        return service.totalDueReport(user, request, new Paging(page == null ? 0 : page, size == null ? 0 : size));
    }

    @PostMapping("/download-totalDueReportExcel")
    public void totalDueReportExcel(@AuthenticationPrincipal PortalSessionUser user,
                                    @RequestBody @Valid TotalDueRequest request, HttpServletResponse response) {
        LegacyXls xls = new LegacyXls("NDC Report", 28).title(" NDCReport ", 13, 3)
                .header(List.of("Sr.NO.", "Product Type", "Invoice Date", "Invoice Number", "Customer Name",
                        "Booking RefNo", "Customer Type", "Amount Payable To NDC ", "Currency ", "Agency Name",
                        "Branch Name"));
        int n = 1;
        double total = 0;
        for (ReportService.TotalDueData data : service.totalDueReportAll(user, request)) {
            TotalDueRow row = data.row();
            xls.row(Arrays.asList(n++, "Flight",
                    data.invoiceTime() == null ? null : data.invoiceTime().toString().substring(0, 19),
                    row.invoiceNumber(), row.customerName(), row.bookingReference(), "Retail", money(data.amount()),
                    row.currency(), row.agencyName(), row.branchName()));
            total += data.amount();
        }
        xls.totals(11, 6, "TotalAmount", money(total));
        xls.writeTo(response, "Total Due Report.xls");
    }

    // ---------------------------------------------------------------- helpers

    /** Legacy {@code DecimalFormat("0.000")}, written as text. */
    private static String money(double value) {
        return BigDecimal.valueOf(value).setScale(3, RoundingMode.HALF_EVEN).toPlainString();
    }

    private static String isoDay(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime().toLocalDate().toString();
    }
}
