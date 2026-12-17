package com.odeysys.admin.report.controller;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.report.dto.BookingReportRequest;
import com.odeysys.admin.report.dto.BookingReportRow;
import com.odeysys.admin.report.dto.SalesPage;
import com.odeysys.admin.report.dto.SalesRequest;
import com.odeysys.admin.report.dto.StatementPage;
import com.odeysys.admin.report.dto.StatementRequest;
import com.odeysys.admin.report.dto.TotalDueRequest;
import com.odeysys.admin.report.dto.TotalDueRow;
import com.odeysys.admin.report.service.BookingReportService;
import com.odeysys.admin.report.service.SalesService;
import com.odeysys.admin.report.service.StatementService;
import com.odeysys.admin.report.service.TotalDueService;
import com.odeysys.common.web.PaginatedResponse;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The admin reports; same paths and bodies as legacy {@code ReportsControllerV2}. */
@RestController
@RequestMapping("/Admin2/reports")
@RequiredArgsConstructor
public class ReportController {

    private final TotalDueService totalDue;
    private final StatementService statement;
    private final SalesService sales;
    private final BookingReportService bookings;

    @PostMapping("/total-due-report")
    public PaginatedResponse<TotalDueRow> totalDue(@AuthenticationPrincipal AdminSessionUser user,
                                                   @RequestBody @Valid TotalDueRequest request,
                                                   @RequestParam(required = false) Integer page,
                                                   @RequestParam(required = false) Integer size) {
        return totalDue.search(user, request, page, size);
    }

    /** The page and size the frontend sends are ignored: the file holds every row, as legacy. */
    @PostMapping("/download-totalDueReportExcel")
    public void totalDueExcel(@AuthenticationPrincipal AdminSessionUser user, @RequestBody @Valid TotalDueRequest request,
                              HttpServletResponse response) {
        totalDue.excel(user, request).writeTo(response, "Total Due Report.xls");
    }

    @PostMapping("/statement-report")
    public StatementPage statement(@AuthenticationPrincipal AdminSessionUser user,
                                   @RequestBody @Valid StatementRequest request,
                                   @RequestParam(required = false) Integer page,
                                   @RequestParam(required = false) Integer size) {
        return statement.search(user, request, page, size);
    }

    /** Every row; the page and size the frontend sends are ignored, as legacy. */
    @PostMapping("/download-statementReportExcel")
    public void statementExcel(@AuthenticationPrincipal AdminSessionUser user, @RequestBody @Valid StatementRequest request,
                               HttpServletResponse response) {
        statement.excel(user, request).writeTo(response, "Statement Report.xls");
    }

    @PostMapping("/sales-report")
    public SalesPage sales(@AuthenticationPrincipal AdminSessionUser user, @RequestBody @Valid SalesRequest request,
                           @RequestParam(required = false) Integer page,
                           @RequestParam(required = false) Integer size) {
        return sales.search(user, request, page, size);
    }

    @PostMapping("/download-excel-sales-report")
    public void salesExcel(@AuthenticationPrincipal AdminSessionUser user, @RequestBody @Valid SalesRequest request,
                           HttpServletResponse response) {
        sales.excel(user, request).writeTo(response, "Sales_Report.xls");
    }

    @PostMapping("/bookReport")
    public PaginatedResponse<BookingReportRow> bookings(@AuthenticationPrincipal AdminSessionUser user,
                                                       @RequestBody @Valid BookingReportRequest request,
                                                       @RequestParam(required = false) Integer page,
                                                       @RequestParam(required = false) Integer size) {
        return bookings.search(user, request, page, size);
    }

    /** An .xls workbook sent with legacy's zip content type and name. */
    @PostMapping("/downloadBookingReport")
    public void bookingsExcel(@AuthenticationPrincipal AdminSessionUser user, @RequestBody @Valid BookingReportRequest request,
                              HttpServletResponse response) {
        bookings.excel(user, request).writeAs(response, "application/zip", "attachment; filename=Booking_Report.zip");
    }
}
