package com.odeysys.admin.report.controller;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.report.dto.AgencyCategory;
import com.odeysys.admin.report.dto.AgencyWalletRequest;
import com.odeysys.admin.report.dto.AgencyWalletRow;
import com.odeysys.admin.report.dto.BookingReportRequest;
import com.odeysys.admin.report.dto.BookingReportRow;
import com.odeysys.admin.report.dto.DailySalesRow;
import com.odeysys.admin.report.dto.FinanceReportRequest;
import com.odeysys.admin.report.dto.FinanceReportRow;
import com.odeysys.admin.report.dto.LedgerRequest;
import com.odeysys.admin.report.dto.LedgerRow;
import com.odeysys.admin.report.dto.QuotationReportRequest;
import com.odeysys.admin.report.dto.QuotationReportRow;
import com.odeysys.admin.report.dto.ReleasedPnrRow;
import com.odeysys.admin.report.dto.SalesPage;
import com.odeysys.admin.report.dto.SalesRequest;
import com.odeysys.admin.report.dto.StatementPage;
import com.odeysys.admin.report.dto.SyncPnrRequest;
import com.odeysys.admin.report.dto.SyncPnrRow;
import com.odeysys.admin.report.dto.StatementRequest;
import com.odeysys.admin.report.dto.TotalDueRequest;
import com.odeysys.admin.report.dto.TransferPnrRequest;
import com.odeysys.admin.report.dto.TransferPnrRow;
import com.odeysys.admin.report.dto.TotalDueRow;
import com.odeysys.admin.report.dto.WalletHistoryRow;
import com.odeysys.admin.report.service.AgencyCategoryService;
import com.odeysys.admin.report.service.AgencyWalletService;
import com.odeysys.admin.report.service.BookingReportService;
import com.odeysys.admin.report.service.DailySalesService;
import com.odeysys.admin.report.service.FinanceReportService;
import com.odeysys.admin.report.service.LedgerService;
import com.odeysys.admin.report.service.QuotationReportService;
import com.odeysys.admin.report.service.ReleasedPnrService;
import com.odeysys.admin.report.service.SalesService;
import com.odeysys.admin.report.service.StatementService;
import com.odeysys.admin.report.service.SyncPnrService;
import com.odeysys.admin.report.service.TotalDueService;
import com.odeysys.admin.report.service.TransferPnrService;
import com.odeysys.admin.report.service.WalletHistoryService;
import com.odeysys.common.web.PaginatedResponse;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** The admin reports; same paths and bodies as legacy {@code ReportsControllerV2}. */
@RestController
@RequestMapping("/Admin2/reports")
@RequiredArgsConstructor
public class ReportController {

    private final TotalDueService totalDue;
    private final StatementService statement;
    private final SalesService sales;
    private final BookingReportService bookings;
    private final SyncPnrService syncs;
    private final ReleasedPnrService releases;
    private final QuotationReportService quotations;
    private final TransferPnrService transfers;
    private final DailySalesService dailySales;
    private final AgencyCategoryService categories;
    private final FinanceReportService finance;
    private final AgencyWalletService wallets;
    private final WalletHistoryService walletHistory;
    private final LedgerService ledger;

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

    @PostMapping("/sync-pnr-report")
    public PaginatedResponse<SyncPnrRow> syncs(@RequestBody @Valid SyncPnrRequest request,
                                               @RequestParam(required = false) Integer page,
                                               @RequestParam(required = false) Integer size) {
        return syncs.search(request, page, size);
    }

    @PostMapping("/download-sync-pnr-report-excel")
    public void syncsExcel(@RequestBody @Valid SyncPnrRequest request, HttpServletResponse response) {
        syncs.excel(request).writeTo(response, "SyncPNR_Report.xls");
    }

    @GetMapping("/release-pnr-report")
    public PaginatedResponse<ReleasedPnrRow> releases(@RequestParam String releasedPNRFromDate,
                                                      @RequestParam String releasedPNRToDate,
                                                      @RequestParam(required = false) String orderId,
                                                      @RequestParam(required = false) String fbBookingRefNo,
                                                      @RequestParam(defaultValue = "0") int page,
                                                      @RequestParam(defaultValue = "0") int size) {
        return releases.search(releasedPNRFromDate, releasedPNRToDate, orderId, fbBookingRefNo, page, size);
    }

    /** Every match; page and size are accepted and ignored. */
    @GetMapping("/release-pnr-report/export")
    public void releasesExcel(@RequestParam String releasedPNRFromDate, @RequestParam String releasedPNRToDate,
                              @RequestParam(required = false) String orderId,
                              @RequestParam(required = false) String fbBookingRefNo, HttpServletResponse response) {
        releases.excel(releasedPNRFromDate, releasedPNRToDate, orderId, fbBookingRefNo)
                .writeTo(response, "Release_PNR_Report.xls");
    }

    @PostMapping("/quotationReport")
    public PaginatedResponse<QuotationReportRow> quotations(@AuthenticationPrincipal AdminSessionUser user,
                                                            @RequestBody @Valid QuotationReportRequest request,
                                                            @RequestParam(required = false) Integer page,
                                                            @RequestParam(required = false) Integer size) {
        return quotations.search(user, request, page, size);
    }

    /** Every quote; the frontend calls it with a trailing slash and a page, which is ignored. */
    @PostMapping("/downloadQuotationReport")
    public void quotationsExcel(@AuthenticationPrincipal AdminSessionUser user,
                                @RequestBody @Valid QuotationReportRequest request, HttpServletResponse response) {
        quotations.excel(user, request).writeTo(response, "Quote_Report.xls");
    }

    /** The frontend calls it with a trailing slash. */
    @PostMapping("/transfer-pnr")
    public PaginatedResponse<TransferPnrRow> transfers(@AuthenticationPrincipal AdminSessionUser user,
                                                       @RequestBody @Valid TransferPnrRequest request,
                                                       @RequestParam(required = false) Integer page,
                                                       @RequestParam(required = false) Integer size) {
        return transfers.search(user, request, page, size);
    }

    /** Every transfer; page and size are ignored. */
    @PostMapping("/transfer-pnr/export")
    public void transfersExcel(@AuthenticationPrincipal AdminSessionUser user, @RequestBody @Valid TransferPnrRequest request,
                               HttpServletResponse response) {
        transfers.excel(user, request).writeTo(response, "transfer_pnr_report.xls");
    }

    @GetMapping("/daily-sales-report")
    public PaginatedResponse<DailySalesRow> dailySales(@AuthenticationPrincipal AdminSessionUser user,
                                                       @RequestParam Integer branchId,
                                                       @RequestParam(required = false) Integer agencyId,
                                                       @RequestParam String invoiceFromDate, @RequestParam String invoiceToDate,
                                                       @RequestParam(required = false) Integer page,
                                                       @RequestParam(required = false) Integer size) {
        return dailySales.search(user, branchId, agencyId, invoiceFromDate, invoiceToDate, page, size);
    }

    /** Every line; page and size are not read (the frontend sends "undefined"). */
    @GetMapping("/daily-sales-report/export")
    public void dailySalesExcel(@AuthenticationPrincipal AdminSessionUser user, @RequestParam Integer branchId,
                                @RequestParam(required = false) Integer agencyId, @RequestParam String invoiceFromDate,
                                @RequestParam String invoiceToDate, HttpServletResponse response) {
        dailySales.excel(user, branchId, agencyId, invoiceFromDate, invoiceToDate)
                .writeTo(response, "Daily Sales Report.xlsx");
    }

    /** The legacy path is misspelled. */
    @GetMapping("/agency-assigment")
    public List<AgencyCategory> agencyCategories(@RequestParam String agencyCode) {
        return categories.of(agencyCode);
    }

    @PostMapping("/financeReport")
    public PaginatedResponse<FinanceReportRow> finance(@AuthenticationPrincipal AdminSessionUser user,
                                                       @RequestBody @Valid FinanceReportRequest request,
                                                       @RequestParam(required = false) Integer page,
                                                       @RequestParam(required = false) Integer size) {
        return finance.search(user, request, page, size);
    }

    /** Every row as Finance_Report.csv in a zip. */
    @PostMapping("/downloadFinanceReport")
    public void downloadFinance(@AuthenticationPrincipal AdminSessionUser user,
                                @RequestBody @Valid FinanceReportRequest request, HttpServletResponse response) {
        finance.download(user, request, response);
    }

    @PostMapping("/agency-wallet")
    public PaginatedResponse<AgencyWalletRow> agencyWallets(@AuthenticationPrincipal AdminSessionUser user,
                                                            @RequestBody @Valid AgencyWalletRequest request,
                                                            @RequestParam(required = false) Integer page,
                                                            @RequestParam(required = false) Integer size) {
        return wallets.search(user, request, page, size);
    }

    @PostMapping("/download-agency-wallet-report-excel")
    public void downloadAgencyWallets(@AuthenticationPrincipal AdminSessionUser user,
                                      @RequestBody @Valid AgencyWalletRequest request, HttpServletResponse response) {
        wallets.excel(user, request).writeTo(response, "Wallet_Report.xls");
    }

    /** The reports page calls it on opening; legacy only filled session values no API reads. */
    @GetMapping({"", "/"})
    public void reports() {
        // nothing to prepare
    }

    @GetMapping("/wallet-history-report")
    public PaginatedResponse<WalletHistoryRow> walletHistory(@AuthenticationPrincipal AdminSessionUser user,
                                                             @RequestParam("group-id") int groupId,
                                                             @RequestParam("invoice-from-date") String fromDate,
                                                             @RequestParam("invoice-to-date") String toDate,
                                                             @RequestParam(required = false) Integer page,
                                                             @RequestParam(required = false) Integer size) {
        return walletHistory.search(user, groupId, fromDate, toDate, page, size);
    }

    @GetMapping("/wallet-history-report/download")
    public void downloadWalletHistory(@AuthenticationPrincipal AdminSessionUser user,
                                      @RequestParam("group-id") int groupId,
                                      @RequestParam("invoice-from-date") String fromDate,
                                      @RequestParam("invoice-to-date") String toDate, HttpServletResponse response) {
        walletHistory.excel(user, groupId, fromDate, toDate).writeTo(response, "walletHistory.xls");
    }

    @PostMapping("/AR-ledger")
    public PaginatedResponse<LedgerRow> ledger(@AuthenticationPrincipal AdminSessionUser user,
                                               @RequestBody @Valid LedgerRequest request,
                                               @RequestParam(required = false) Integer page,
                                               @RequestParam(required = false) Integer size) {
        return ledger.search(user, request, page, size);
    }

    @PostMapping("/download-AR-ledger-report-excel")
    public void downloadLedger(@AuthenticationPrincipal AdminSessionUser user, @RequestBody @Valid LedgerRequest request,
                               HttpServletResponse response) {
        ledger.excel(user, request).writeTo(response, "Ledger Report.xlsx");
    }
}
