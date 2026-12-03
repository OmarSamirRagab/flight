package com.odeysys.portal.report.controller;

import com.odeysys.common.web.PaginatedResponse;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.report.dto.BookingReportRequest;
import com.odeysys.portal.report.dto.BookingReportRow;
import com.odeysys.portal.report.dto.SalesPage;
import com.odeysys.portal.report.dto.SalesReportRequest;
import com.odeysys.portal.report.dto.StatementPage;
import com.odeysys.portal.report.dto.StatementReportRequest;
import com.odeysys.portal.report.dto.TotalDueRequest;
import com.odeysys.portal.report.dto.TotalDueRow;
import com.odeysys.portal.report.model.Paging;
import com.odeysys.portal.report.service.ReportExcelService;
import com.odeysys.portal.report.service.ReportService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Agent reports and their spreadsheets; same paths as legacy {@code ReportsControllerV2} /
 * {@code ReportsControllerPortalV2}. Spreadsheets reproduce the legacy layout (see {@link ReportExcelService}).
 */
@RestController
@RequestMapping("/v2/reports")
@RequiredArgsConstructor
public class ReportController {

    private final ReportService service;
    private final ReportExcelService excel;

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
        excel.bookingReport(user, request).writeTo(response, "Booking_Report.xls");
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
        excel.salesReport(user, request).writeTo(response, "Sales_Report.xls");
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
        excel.statementReport(user, request).writeTo(response, "Statement_Report.xls");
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
        excel.totalDueReport(user, request).writeTo(response, "Total Due Report.xls");
    }
}
