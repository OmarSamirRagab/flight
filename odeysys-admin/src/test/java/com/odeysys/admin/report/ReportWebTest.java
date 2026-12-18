package com.odeysys.admin.report;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.config.SecurityConfig;
import com.odeysys.admin.report.controller.PnrHistoryController;
import com.odeysys.admin.report.controller.ReportController;
import com.odeysys.admin.report.dto.AgencyCategory;
import com.odeysys.admin.report.dto.AgencyWalletRow;
import com.odeysys.admin.report.dto.FinanceReportRow;
import com.odeysys.admin.report.dto.LedgerRow;
import com.odeysys.admin.report.dto.PnrHistoryRow;
import com.odeysys.admin.report.service.LedgerService;
import com.odeysys.common.error.legacy.LegacyMessageException;
import com.odeysys.admin.report.dto.WalletHistoryRow;
import com.odeysys.admin.report.service.WalletHistoryService;
import com.odeysys.admin.report.service.PnrHistoryService;
import com.odeysys.admin.report.service.AgencyWalletService;
import com.odeysys.admin.report.service.FinanceReportService;
import com.odeysys.admin.report.dto.BookingReportRequest;
import com.odeysys.admin.report.dto.BookingReportRow;
import com.odeysys.admin.report.dto.DailySalesRow;
import com.odeysys.admin.report.dto.QuotationReportRequest;
import com.odeysys.admin.report.dto.QuotationReportRow;
import com.odeysys.admin.report.dto.ReleasedPnrRow;
import com.odeysys.admin.report.dto.SalesPage;
import com.odeysys.admin.report.dto.SalesRequest;
import com.odeysys.admin.report.dto.SalesRow;
import com.odeysys.admin.report.dto.StatementPage;
import com.odeysys.admin.report.dto.SyncPnrRequest;
import com.odeysys.admin.report.dto.SyncPnrRow;
import com.odeysys.admin.report.dto.StatementRequest;
import com.odeysys.admin.report.dto.StatementRow;
import com.odeysys.admin.report.dto.TotalDueRequest;
import com.odeysys.admin.report.dto.TotalDueRow;
import com.odeysys.admin.report.dto.TransferPnrRequest;
import com.odeysys.admin.report.dto.TransferPnrRow;
import com.odeysys.admin.report.service.AgencyCategoryService;
import com.odeysys.admin.report.service.BookingReportService;
import com.odeysys.admin.report.service.DailySalesService;
import com.odeysys.admin.report.service.QuotationReportService;
import com.odeysys.admin.report.service.ReleasedPnrService;
import com.odeysys.admin.report.service.ReportScopeService;
import com.odeysys.admin.report.service.SalesService;
import com.odeysys.admin.report.service.StatementService;
import com.odeysys.admin.report.service.SyncPnrService;
import com.odeysys.admin.report.service.TotalDueService;
import com.odeysys.admin.report.service.TransferPnrService;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.ForbiddenException;
import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.excel.LegacyXls;
import com.odeysys.common.excel.SimpleXlsx;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import com.odeysys.common.web.PaginatedResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The report calls exactly as the report pages of the frontend send them. */
@WebMvcTest(controllers = {ReportController.class, PnrHistoryController.class}, properties = {
        "odeysys.web.allowed-origins=https://admin.example",
        "odeysys.web.correlation-header=X-Correlation-Id",
        "odeysys.security.login-attempts.max-attempts=5",
        "odeysys.security.login-attempts.lock-time=30",
        "odeysys.security.login-attempts.lock-unit=MINUTES",
        "odeysys.messaging.url=http://localhost:1",
        "odeysys.messaging.client-id=test",
        "odeysys.messaging.api-key=test",
        "odeysys.messaging.accept=application/json"})
@Import({SecurityConfig.class, CommonInfrastructureConfig.class, JacksonCompatibilityConfig.class})
class ReportWebTest {

    private static final String PATH = "/Admin2/reports";
    private static final String TOTAL_DUE = """
            {"branchIds": [10], "agencyIds": [-11], "invoiceFromDate": "2026-01-01", "invoiceToDate": "2026-01-31",
             "invoiceNumber": null, "customerName": null, "bookingReference": null}""";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private TotalDueService totalDue;

    @MockitoBean
    private StatementService statement;

    @MockitoBean
    private SalesService sales;

    @MockitoBean
    private BookingReportService bookings;

    @MockitoBean
    private SyncPnrService syncs;

    @MockitoBean
    private ReleasedPnrService releases;

    @MockitoBean
    private QuotationReportService quotations;

    @MockitoBean
    private TransferPnrService transfers;

    @MockitoBean
    private DailySalesService dailySales;

    @MockitoBean
    private FinanceReportService finance;

    @MockitoBean
    private AgencyWalletService wallets;

    @MockitoBean
    private PnrHistoryService pnrHistory;

    @MockitoBean
    private WalletHistoryService walletHistory;

    @MockitoBean
    private LedgerService ledger;

    @MockitoBean
    private AgencyCategoryService categories;

    @MockitoBean
    private UserRepository userRepository;

    private MockHttpSession loggedIn() {
        User user = mock(User.class);
        when(user.isActive()).thenReturn(true);
        when(userRepository.findById(9)).thenReturn(Optional.of(user));
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SessionAttributes.LOGGEDIN_USER, AdminSessionUser.builder().userId(9).build());
        return session;
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void needsASession() throws Exception {
        mvc.perform(json(post(PATH + "/total-due-report"), TOTAL_DUE)).andExpect(status().isTemporaryRedirect());
        mvc.perform(json(post(PATH + "/download-totalDueReportExcel"), TOTAL_DUE)).andExpect(status().isTemporaryRedirect());
        for (String path : List.of("/statement-report", "/download-statementReportExcel", "/sales-report",
                "/download-excel-sales-report", "/bookReport", "/downloadBookingReport", "/sync-pnr-report", "/download-sync-pnr-report-excel", "/quotationReport", "/downloadQuotationReport", "/transfer-pnr", "/transfer-pnr/export", "/financeReport", "/downloadFinanceReport", "/agency-wallet", "/download-agency-wallet-report-excel", "/AR-ledger", "/download-AR-ledger-report-excel")) {
            mvc.perform(json(post(PATH + path), TOTAL_DUE)).andExpect(status().isTemporaryRedirect());
        }
        mvc.perform(get(PATH + "/release-pnr-report?releasedPNRFromDate=2026-01-01&releasedPNRToDate=2026-01-31"))
                .andExpect(status().isTemporaryRedirect());
        mvc.perform(get(PATH + "/release-pnr-report/export?releasedPNRFromDate=2026-01-01&releasedPNRToDate=2026-01-31"))
                .andExpect(status().isTemporaryRedirect());
        mvc.perform(get(PATH + "/daily-sales-report?branchId=10&invoiceFromDate=2026-01-01&invoiceToDate=2026-01-31"))
                .andExpect(status().isTemporaryRedirect());
        mvc.perform(get(PATH + "/agency-assigment?agencyCode=AGN11")).andExpect(status().isTemporaryRedirect());
        mvc.perform(json(post("/Admin2/pnrHistoryReport"), TOTAL_DUE)).andExpect(status().isTemporaryRedirect());
        mvc.perform(get(PATH + "/")).andExpect(status().isTemporaryRedirect());
        mvc.perform(get(PATH + "/wallet-history-report?group-id=11&invoice-from-date=2026-01-01&invoice-to-date=2026-01-31"))
                .andExpect(status().isTemporaryRedirect());
        mvc.perform(json(post("/Admin2/downloadPnrHistoryReportTest"), TOTAL_DUE)).andExpect(status().isTemporaryRedirect());
    }

    @Test
    void searchesTheTotalDue() throws Exception {
        MockHttpSession session = loggedIn();
        TotalDueRequest request = new TotalDueRequest(List.of(10), List.of(-11), "2026-01-01", "2026-01-31", null, null, null);
        when(totalDue.search(any(), eq(request), eq(1), eq(10))).thenReturn(new PaginatedResponse<>(List.of(
                new TotalDueRow("Cairo", null, "10-01-2026", "", "Adam Doe", "FB1", 100.124, "EGP", "Flight", "Retail")), 1));
        mvc.perform(json(post(PATH + "/total-due-report?&size=10&page=1"), TOTAL_DUE).session(session))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"branchName\":\"Cairo\",\"agencyName\":null,"
                        + "\"invoiceDate\":\"10-01-2026\",\"invoiceNumber\":\"\",\"customerName\":\"Adam Doe\","
                        + "\"bookingReference\":\"FB1\",\"amountPayable\":100.124,\"currency\":\"EGP\","
                        + "\"productType\":\"Flight\",\"customerType\":\"Retail\"}],\"total\":1}"));
        mvc.perform(json(post(PATH + "/total-due-report"), "{\"invoiceFromDate\": \"01/01/2026\", \"invoiceToDate\": \"2026-01-31\"}")
                .session(session)).andExpect(status().isBadRequest());
        mvc.perform(json(post(PATH + "/total-due-report"), "{\"invoiceToDate\": \"2026-01-31\"}").session(session))
                .andExpect(status().isBadRequest());
    }

    @Test
    void downloadsTheTotalDue() throws Exception {
        MockHttpSession session = loggedIn();
        when(totalDue.excel(any(), any())).thenReturn(new LegacyXls("x", 10));
        mvc.perform(json(post(PATH + "/download-totalDueReportExcel?size=10&page=1"), TOTAL_DUE).session(session))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/vnd.ms-excel"))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"Total Due Report.xls\""));
    }

    @Test
    void outOfScopeIs403() throws Exception {
        MockHttpSession session = loggedIn();
        when(totalDue.search(any(), any(), any(), any())).thenThrow(new ForbiddenException(ReportScopeService.NOT_AUTHORIZED));
        mvc.perform(json(post(PATH + "/total-due-report?size=10&page=1"), TOTAL_DUE).session(session))
                .andExpect(status().isForbidden())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(ReportScopeService.NOT_AUTHORIZED)));
    }

    @Test
    void searchesAndDownloadsTheStatement() throws Exception {
        MockHttpSession session = loggedIn();
        String body = """
                {"branchIds": [10], "agencyIds": [-11], "invoiceFromDate": "2026-01-01", "invoiceToDate": "2026-01-31"}""";
        when(statement.search(any(), eq(new StatementRequest(List.of(10), List.of(-11), "2026-01-01", "2026-01-31")), eq(1), eq(10)))
                .thenReturn(new StatementPage(List.of(new StatementRow("Cairo", "Nile", "AGN11", "Flight", "Adam",
                        "10-1-2026 10:00:00", "PNR", "TK", "Booked", "TR1", "Sara", "CAI-DXB", 100.125, 2.5, 100.125, null,
                        900.5, "MS")), 1, "2026-01-20 05:00:00.0"));
        mvc.perform(json(post(PATH + "/statement-report?size=10&page=1"), body).session(session))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"branchName\":\"Cairo\",\"agencyName\":\"Nile\","
                        + "\"orgId\":\"AGN11\",\"productName\":\"Flight\",\"passengerName\":\"Adam\","
                        + "\"bookingDate\":\"10-1-2026 10:00:00\",\"airlinePnr\":\"PNR\",\"ticketNumber\":\"TK\","
                        + "\"transactionStatus\":\"Booked\",\"transactionId\":\"TR1\",\"initiatedBy\":\"Sara\","
                        + "\"route\":\"CAI-DXB\",\"totalPayable\":100.125,\"discount\":2.5,\"transactionAmountDebit\":100.125,"
                        + "\"transactionAmountCredit\":null,\"walletBalance\":900.5,\"airlineCode\":\"MS\"}],\"total\":1,"
                        + "\"lastModTime\":\"2026-01-20 05:00:00.0\"}"));
        mvc.perform(json(post(PATH + "/statement-report"), "{\"invoiceFromDate\": \"2026-01-01\", \"invoiceToDate\": \"2026-01-31\"}")
                .session(session)).andExpect(status().isBadRequest());
        when(statement.excel(any(), any())).thenReturn(new LegacyXls("x", 10));
        mvc.perform(json(post(PATH + "/download-statementReportExcel?size=10&page=1"), body).session(session))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/vnd.ms-excel"))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"Statement Report.xls\""));
    }

    @Test
    void searchesAndDownloadsTheSales() throws Exception {
        MockHttpSession session = loggedIn();
        String body = """
                {"branchIds": [10], "agencyIds": [-11], "invoiceFromDate": "2026-01-01", "invoiceToDate": "2026-01-31",
                 "paymentDate": null, "invoiceNumber": null, "customerName": null, "transactionId": null}""";
        when(sales.search(any(), eq(new SalesRequest(List.of(10), List.of(-11), "2026-01-01", "2026-01-31", null, null, null, null)),
                eq(1), eq(10))).thenReturn(new SalesPage(List.of(new SalesRow("Cairo", "Nile", "Adam Doe", "10-01-2026", "T1",
                "INV1", "Amadeus", "Sara", 100.0, 18.0, 118.0)), 1, 118.0));
        mvc.perform(json(post(PATH + "/sales-report?size=10&page=1"), body).session(session))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"branchName\":\"Cairo\",\"agencyName\":\"Nile\","
                        + "\"customerName\":\"Adam Doe\",\"paymentDate\":\"10-01-2026\",\"txnId\":\"T1\","
                        + "\"invoiceNumber\":\"INV1\",\"supplierName\":\"Amadeus\",\"agentName\":\"Sara\","
                        + "\"payableToNdc\":100.0,\"totalMarkup\":18.0,\"salesAmount\":118.0}],\"total\":1,\"totalAmount\":118.0}"));
        mvc.perform(json(post(PATH + "/sales-report"), body.replace("\"paymentDate\": null", "\"paymentDate\": \"11/01/2026\""))
                .session(session)).andExpect(status().isBadRequest());
        when(sales.excel(any(), any())).thenReturn(new LegacyXls("x", 10));
        mvc.perform(json(post(PATH + "/download-excel-sales-report"), body).session(session))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"Sales_Report.xls\""));
    }

    @Test
    void searchesAndDownloadsTheBookings() throws Exception {
        MockHttpSession session = loggedIn();
        String body = """
                {"branchIds": [10], "agencyIds": [-11], "fromBookingDate": "2026-01-01", "toBookingDate": "2026-01-31",
                 "email": "", "clientName": "", "phoneNumber": "", "startTripDate": "", "endTripDate": "", "invoiceNo": "",
                 "bookingRef": "", "airlinePNR": "", "ticketNumber": "", "ticketStatusId": ""}""";
        BookingReportRequest request = new BookingReportRequest(List.of(10), List.of(-11), "2026-01-01", "2026-01-31", "", "",
                "", "", "", "", "", "", "", "");
        when(bookings.search(any(), eq(request), eq(1), eq(10))).thenReturn(new PaginatedResponse<>(List.of(
                new BookingReportRow("Cairo", "Nile", "FB1", "INV1", "Adam Doe", "2026-01-10 10:00:00.0", null, 2, "Sara",
                        "Booked", 0, 1, "ORD1")), 1));
        mvc.perform(json(post(PATH + "/bookReport?size=10&page=1"), body).session(session))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"branchName\":\"Cairo\",\"agencyName\":\"Nile\","
                        + "\"bookingRefNo\":\"FB1\",\"invoiceNo\":\"INV1\",\"clientName\":\"Adam Doe\","
                        + "\"bookingDate\":\"2026-01-10 10:00:00.0\",\"startDate\":null,\"noOfPax\":2,\"agentName\":\"Sara\","
                        + "\"status\":\"Booked\",\"productType\":0,\"clientType\":1,\"orderId\":\"ORD1\"}],\"total\":1}"));
        mvc.perform(json(post(PATH + "/bookReport"), body.replace("\"2026-01-01\"", "\"01/01/2026\"")).session(session))
                .andExpect(status().isBadRequest());
        when(bookings.excel(any(), any())).thenReturn(new LegacyXls("x", 10));
        mvc.perform(json(post(PATH + "/downloadBookingReport?"), body).session(session))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/zip"))
                .andExpect(header().string("Content-Disposition", "attachment; filename=Booking_Report.zip"));
    }

    @Test
    void searchesAndDownloadsTheSyncs() throws Exception {
        MockHttpSession session = loggedIn();
        String body = """
                {"fromDate": "2026-01-01", "toDate": "2026-01-31", "orderId": "", "bookingReference": ""}""";
        when(syncs.search(eq(new SyncPnrRequest("2026-01-01", "2026-01-31", "", "")), eq(1), eq(10)))
                .thenReturn(new PaginatedResponse<>(List.of(new SyncPnrRow("ORD1", "FB1", 2, "PNR1", "2026-01-10 09:05:11.0", 7,
                        "Sara Ali")), 1));
        mvc.perform(json(post(PATH + "/sync-pnr-report?&size=10&page=1"), body).session(session))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"orderId\":\"ORD1\",\"fbBookingRefNo\":\"FB1\",\"syncCount\":2,"
                        + "\"pnr\":\"PNR1\",\"creationTime\":\"2026-01-10 09:05:11.0\",\"pccId\":7,\"userName\":\"Sara Ali\"}],"
                        + "\"total\":1}"));
        mvc.perform(json(post(PATH + "/sync-pnr-report"), "{\"toDate\": \"2026-01-31\"}").session(session))
                .andExpect(status().isBadRequest());
        when(syncs.excel(any())).thenReturn(new LegacyXls("x", 10));
        mvc.perform(json(post(PATH + "/download-sync-pnr-report-excel?size=10&page=1"), body).session(session))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"SyncPNR_Report.xls\""));
    }

    @Test
    void searchesAndDownloadsTheReleasedPnrs() throws Exception {
        MockHttpSession session = loggedIn();
        when(releases.search("2026-01-01", "2026-01-31", null, "FB1", 1, 10)).thenReturn(new PaginatedResponse<>(List.of(
                new ReleasedPnrRow("sara", "ORD1", "FB1", "Amadeus", "SP1", "Cairo", "", "Flight", "2026-01-10 14:03:22.0")), 1));
        mvc.perform(get(PATH + "/release-pnr-report?releasedPNRFromDate=2026-01-01&releasedPNRToDate=2026-01-31"
                        + "&fbBookingRefNo=FB1&size=10&page=1").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"userName\":\"sara\",\"orderId\":\"ORD1\",\"fbBookingRef\":\"FB1\","
                        + "\"supplierName\":\"Amadeus\",\"supplierPNR\":\"SP1\",\"branchName\":\"Cairo\",\"agencyName\":\"\","
                        + "\"serviceType\":\"Flight\",\"releasedTime\":\"2026-01-10 14:03:22.0\"}],\"total\":1}"));
        when(releases.search("2026-01-01", "2026-06-30", null, null, 0, 0))
                .thenThrow(new ConflictException(ReleasedPnrService.RANGE_TOO_LONG));
        mvc.perform(get(PATH + "/release-pnr-report?releasedPNRFromDate=2026-01-01&releasedPNRToDate=2026-06-30")
                        .session(session))
                .andExpect(status().isConflict())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(ReleasedPnrService.RANGE_TOO_LONG)));
        when(releases.excel("2026-01-01", "2026-01-31", null, null)).thenReturn(new LegacyXls("x", 10));
        mvc.perform(get(PATH + "/release-pnr-report/export?releasedPNRFromDate=2026-01-01&releasedPNRToDate=2026-01-31"
                        + "&size=10&page=2").session(session))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"Release_PNR_Report.xls\""));
    }

    @Test
    void searchesAndDownloadsTheQuotations() throws Exception {
        MockHttpSession session = loggedIn();
        String body = """
                {"branchId": 948, "agencyIds": [], "quotesNo": "", "name": "", "email": "", "dateType": 0,
                 "fromDate": "", "toDate": "", "duration": 0, "quoteStatusValue": ["-1"]}""";
        QuotationReportRequest request = new QuotationReportRequest(948, List.of(), "", "", null, "", 0, "", "", null, 0,
                List.of("-1"));
        when(quotations.search(any(), eq(request), eq(1), eq(10))).thenReturn(new PaginatedResponse<>(List.of(
                new QuotationReportRow("Q1", "Adam", null, "100", "a@b.com", "2026-12-17 10:20:30.0", "2026-12-20 00:00:00.0",
                        "Nile", 0, 0, "OneWay")), 1));
        mvc.perform(json(post(PATH + "/quotationReport?&size=10&page=1"), body).session(session))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"quotesNo\":\"Q1\",\"clientName\":\"Adam\",\"companyName\":null,"
                        + "\"mobileNo\":\"100\",\"emailId\":\"a@b.com\",\"creationDate\":\"2026-12-17 10:20:30.0\","
                        + "\"travelDate\":\"2026-12-20 00:00:00.0\",\"agentName\":\"Nile\",\"status\":0,\"productType\":0,"
                        + "\"tripType\":\"OneWay\"}],\"total\":1}"));
        mvc.perform(json(post(PATH + "/quotationReport"), "{\"agencyIds\": []}").session(session))
                .andExpect(status().isBadRequest());
        when(quotations.excel(any(), any())).thenReturn(new LegacyXls("x", 10));
        mvc.perform(json(post(PATH + "/downloadQuotationReport/?size=10&page=1"), body).session(session))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"Quote_Report.xls\""));
    }

    @Test
    void searchesAndDownloadsTheTransfers() throws Exception {
        MockHttpSession session = loggedIn();
        String body = """
                {"branchIds": [10], "agencyIds": [-11], "fromDate": "01-01-2026", "toDate": "31-01-2026"}""";
        when(transfers.search(any(), eq(new TransferPnrRequest(List.of(10), List.of(-11), "01-01-2026", "31-01-2026")), eq(1),
                eq(10))).thenReturn(new PaginatedResponse<>(List.of(new TransferPnrRow("FB1", "P1", "AGN11", "Nile", "AGN21",
                "Pyramid", "2026-01-10 11:00:00.0", "Approved", "Sara")), 1));
        mvc.perform(json(post(PATH + "/transfer-pnr/?size=10&page=1"), body).session(session))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"bookingRef\":\"FB1\",\"pnrNumber\":\"P1\","
                        + "\"sourceAgencyCode\":\"AGN11\",\"sourceAgencyName\":\"Nile\",\"targetAgencyCode\":\"AGN21\","
                        + "\"targetAgencyName\":\"Pyramid\",\"transferTime\":\"2026-01-10 11:00:00.0\","
                        + "\"transferStatus\":\"Approved\",\"createdBy\":\"Sara\"}],\"total\":1}"));
        mvc.perform(json(post(PATH + "/transfer-pnr"), body.replace("01-01-2026", "2026-01-01")).session(session))
                .andExpect(status().isBadRequest());
        when(transfers.excel(any(), any())).thenReturn(new LegacyXls("x", 10));
        mvc.perform(json(post(PATH + "/transfer-pnr/export?size=10&page=1"), body).session(session))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"transfer_pnr_report.xls\""));
    }

    @Test
    void searchesAndDownloadsTheDailySales() throws Exception {
        MockHttpSession session = loggedIn();
        when(dailySales.search(any(), eq(10), eq(11), eq("2026-01-01"), eq("2026-01-31"), eq(1), eq(10)))
                .thenReturn(new PaginatedResponse<>(List.of(new DailySalesRow("Cairo", "Nile", "AGN11", "2026-01-10 10:00:00",
                        "Adult", "Adam", "TK1", "GDS", "AIR", "Booked", "2026-02-01 08:30:00", "CAI-DXB", 1, "Amadeus", "IATA",
                        100.0, 110.5, 100.0, 20.0, 0.0, 10.0, 130.0, null, null, "Cash", "FB1", "ORD1")), 1));
        mvc.perform(get(PATH + "/daily-sales-report?branchId=10&invoiceFromDate=2026-01-01&invoiceToDate=2026-01-31"
                        + "&agencyId=11&size=10&page=1").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"branch\":\"Cairo\",\"agencyName\":\"Nile\","
                        + "\"organizationCode\":\"AGN11\",\"bookingTime\":\"2026-01-10 10:00:00\",\"passengerType\":\"Adult\","
                        + "\"clientName\":\"Adam\",\"ticketNumber\":\"TK1\",\"gdsPnr\":\"GDS\",\"airlinePnr\":\"AIR\","
                        + "\"status\":\"Booked\",\"travelDate\":\"2026-02-01 08:30:00\",\"route\":\"CAI-DXB\",\"segmentsCount\":1,"
                        + "\"supplier\":\"Amadeus\",\"iataName\":\"IATA\",\"netBasicFare\":100.0,\"grossBasicFare\":110.5,"
                        + "\"totalPayableToSupplier\":100.0,\"netTax\":20.0,\"discount\":0.0,\"profit\":10.0,\"total\":130.0,"
                        + "\"refundAmount\":null,\"refundCommission\":null,\"paymentType\":\"Cash\",\"bookingRef\":\"FB1\","
                        + "\"orderId\":\"ORD1\"}],\"total\":1}"));
        mvc.perform(get(PATH + "/daily-sales-report?invoiceFromDate=2026-01-01&invoiceToDate=2026-01-31").session(session))
                .andExpect(status().isBadRequest());
        when(dailySales.excel(any(), eq(10), eq(null), eq("2026-01-01"), eq("2026-01-31")))
                .thenReturn(new SimpleXlsx("x", "x", List.of("a"), List.of(10)));
        mvc.perform(get(PATH + "/daily-sales-report/export?branchId=10&invoiceFromDate=2026-01-01&invoiceToDate=2026-01-31"
                        + "&page=undefined&size=undefined").session(session))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(SimpleXlsx.CONTENT_TYPE))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"Daily Sales Report.xlsx\""));
    }

    @Test
    void listsTheAgencysCategories() throws Exception {
        MockHttpSession session = loggedIn();
        when(categories.of("AGN11")).thenReturn(List.of(AgencyCategory.of(1, "Tier",
                List.of(new AgencyCategory.Attribute(11, "Gold"), new AgencyCategory.Attribute(12, "Silver")))));
        mvc.perform(get(PATH + "/agency-assigment?agencyCode=AGN11").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string("[{\"valueForExcel\":\"Gold- Silver\",\"CATEGORY_ID\":1,\"CATEGORY_NAME\":\"Tier\","
                        + "\"ASSIGNED_ATTRIBUTES\":[{\"CATEGORY_ATTRIBUTE_ID\":11,\"ATTRIBUTE_NAME\":\"Gold\"},"
                        + "{\"CATEGORY_ATTRIBUTE_ID\":12,\"ATTRIBUTE_NAME\":\"Silver\"}]}]"));
        mvc.perform(get(PATH + "/agency-assigment").session(session)).andExpect(status().isBadRequest());
    }

    @Test
    void searchesAndDownloadsTheFinanceReport() throws Exception {
        MockHttpSession session = loggedIn();
        String body = "{\"branchIds\":[10],\"agencyIds\":[-11],\"dateType\":0,\"fromDate\":\"2026-01-01\","
                + "\"toDate\":\"2026-01-31\",\"cabinClass\":[],\"supplierIds\":[]}";
        when(finance.search(any(), any(), eq(2), eq(20))).thenReturn(new PaginatedResponse<>(List.of(new FinanceReportRow(
                "Cairo", "Nile", "FB1", "", "Adam Doe", "2026-01-10 10:22:33.0", "2026-02-01", 1, "Sam", "S", 0, 1, "",
                "AGN11", "null", "")), 31));
        mvc.perform(json(post(PATH + "/financeReport?page=2&size=20"), body).session(session))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"branchName\":\"Cairo\",\"agencyName\":\"Nile\","
                        + "\"bookingRefNo\":\"FB1\",\"invoiceNo\":\"\",\"clientName\":\"Adam Doe\","
                        + "\"bookingDate\":\"2026-01-10 10:22:33.0\",\"startDate\":\"2026-02-01\",\"noOfPax\":1,"
                        + "\"agentName\":\"Sam\",\"status\":\"S\",\"productType\":0,\"clientType\":1,\"refundDate\":\"\","
                        + "\"agencyCode\":\"AGN11\",\"supplierPaymentMode\":\"null\",\"refundMode\":\"\"}],\"total\":31}"));
        mvc.perform(json(post(PATH + "/financeReport"), "{\"branchIds\":[10],\"fromDate\":\"01/01/2026\","
                + "\"toDate\":\"2026-01-31\"}").session(session)).andExpect(status().isBadRequest());
        mvc.perform(json(post(PATH + "/downloadFinanceReport"), body).session(session)).andExpect(status().isOk());
        verify(finance).download(any(), any(), any());
    }

    @Test
    void searchesAndDownloadsTheAgencyWallets() throws Exception {
        MockHttpSession session = loggedIn();
        String body = "{\"branchIds\":[10],\"agencyIds\":[-11],\"currencyId\":1,\"showOutStanding\":false}";
        when(wallets.search(any(), any(), eq(1), eq(10))).thenReturn(new PaginatedResponse<>(List.of(new AgencyWalletRow(1,
                "Cairo", "Nile", "EGP", 1.0, "AGN11", false, new java.math.BigDecimal("1000.000"),
                new java.math.BigDecimal("250.500"), 12, 30, new java.math.BigDecimal("100.000"),
                new java.math.BigDecimal("5.000"), new java.math.BigDecimal("-145.500"), "2026-01-10 10:22:33.0", null,
                "Egypt", null, "Nasr City")), 3));
        mvc.perform(json(post(PATH + "/agency-wallet?size=10&page=1"), body).session(session))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"id\":1,\"branchName\":\"Cairo\",\"agentName\":\"Nile\","
                        + "\"currencyName\":\"EGP\",\"rateOfExchange\":1.0,\"organizationCode\":\"AGN11\",\"isBlocked\":false,"
                        + "\"creditLimit\":1000.000,\"outStandingBalance\":250.500,\"daysOutStanding\":12,\"creditTerms\":30,"
                        + "\"topUpBalance\":100.000,\"pendingTopUp\":5.000,\"netAmount\":-145.500,"
                        + "\"firstTransactionDate\":\"2026-01-10 10:22:33.0\",\"lastTransactionDate\":null,"
                        + "\"countryName\":\"Egypt\",\"stateName\":null,\"cityName\":\"Nasr City\"}],\"total\":3}"));
        mvc.perform(json(post(PATH + "/agency-wallet"), "{\"branchIds\":[10]}").session(session))
                .andExpect(status().isBadRequest());
        when(wallets.excel(any(), any())).thenReturn(new LegacyXls("x", 10));
        mvc.perform(json(post(PATH + "/download-agency-wallet-report-excel"), body).session(session))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"Wallet_Report.xls\""));
    }

    @Test
    void searchesAndDownloadsThePnrHistory() throws Exception {
        MockHttpSession session = loggedIn();
        String body = "{\"branchIds\":[10],\"agencyIds\":[],\"invoiceFromDate\":\"2026-01-01\",\"invoiceToDate\":\"2026-01-31\"}";
        when(pnrHistory.search(any(), any(), eq(1), eq(10))).thenReturn(new PaginatedResponse<>(List.of(new PnrHistoryRow(
                "Cairo", null, null, "Sara", "P4", "Sabre", "2026-01-31 23:59:59.0", 18, null)), 1));
        mvc.perform(json(post("/Admin2/pnrHistoryReport?size=10&page=1"), body).session(session))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"branchName\":\"Cairo\",\"agencyCode\":null,"
                        + "\"agencyName\":null,\"agentName\":\"Sara\",\"spPnr\":\"P4\",\"supplierName\":\"Sabre\","
                        + "\"importDate\":\"2026-01-31 23:59:59.0\",\"pccId\":18,\"officeId\":null}],\"total\":1}"));
        mvc.perform(json(post("/Admin2/pnrHistoryReport"), "{\"branchIds\":[10],\"invoiceFromDate\":\"01-01-2026\","
                + "\"invoiceToDate\":\"2026-01-31\"}").session(session)).andExpect(status().isBadRequest());
        when(pnrHistory.excel(any(), any())).thenReturn(new LegacyXls("x", 10));
        mvc.perform(json(post("/Admin2/downloadPnrHistoryReportTest"), body).session(session))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"download.xls\""));
    }

    @Test
    void answersTheReportsPage() throws Exception {
        MockHttpSession session = loggedIn();
        mvc.perform(get(PATH + "/").session(session)).andExpect(status().isOk()).andExpect(content().string(""));
        mvc.perform(get(PATH).session(session)).andExpect(status().isOk());
    }

    @Test
    void searchesAndDownloadsTheWalletHistory() throws Exception {
        MockHttpSession session = loggedIn();
        String query = "?group-id=11&invoice-from-date=2026-01-01&invoice-to-date=2026-01-31";
        when(walletHistory.search(any(), eq(11), eq("2026-01-01"), eq("2026-01-31"), eq(1), eq(10)))
                .thenReturn(new PaginatedResponse<>(List.of(
                        new WalletHistoryRow(1, null, "AGN11", null, null, "Start Balance", 0.0, 250.0, null),
                        new WalletHistoryRow(2, 1765880553000L, "AGN11", "ORD1", "T1", "F_Flight", 150.5, 0.0, "EGP")), 3));
        mvc.perform(get(PATH + "/wallet-history-report" + query + "&page=1&size=10").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"id\":1,\"creationTime\":null,\"organizationId\":\"AGN11\","
                        + "\"orderId\":null,\"transactionId\":null,\"type\":\"Start Balance\",\"creditAmount\":0.0,"
                        + "\"debitAmount\":250.0,\"currency\":null},{\"id\":2,\"creationTime\":1765880553000,"
                        + "\"organizationId\":\"AGN11\",\"orderId\":\"ORD1\",\"transactionId\":\"T1\",\"type\":\"F_Flight\","
                        + "\"creditAmount\":150.5,\"debitAmount\":0.0,\"currency\":\"EGP\"}],\"total\":3}"));
        when(walletHistory.search(any(), eq(11), eq("2026-01-01"), eq("2026-01-31"), eq(9), eq(10)))
                .thenReturn(new PaginatedResponse<>(null, 0));
        mvc.perform(get(PATH + "/wallet-history-report" + query + "&page=9&size=10").session(session))
                .andExpect(status().isOk()).andExpect(content().string("{\"payload\":null,\"total\":0}"));
        mvc.perform(get(PATH + "/wallet-history-report?invoice-from-date=2026-01-01&invoice-to-date=2026-01-31")
                .session(session)).andExpect(status().isBadRequest());
        when(walletHistory.excel(any(), eq(11), eq("2026-01-01"), eq("2026-01-31"))).thenReturn(new LegacyXls("x", 10));
        mvc.perform(get(PATH + "/wallet-history-report/download" + query).session(session))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"walletHistory.xls\""));
    }

    @Test
    void searchesAndDownloadsTheLedger() throws Exception {
        MockHttpSession session = loggedIn();
        String body = "{\"branchId\":10,\"agencyId\":null,\"invoiceFromDate\":\"2026-01-01\",\"invoiceToDate\":\"2026-01-31\"}";
        when(ledger.search(any(), any(), eq(1), eq(10))).thenReturn(new PaginatedResponse<>(List.of(new LedgerRow(
                "2026-01-10 10:22:33", "AGN11", "Nile", "P1", "A1", "FB1", "Amadeus", "IATA", "ORD1", "Flight",
                new java.math.BigDecimal("250.500"), new java.math.BigDecimal("0.000"), new java.math.BigDecimal("-1750.500"),
                "EGP", List.of("JOHN SMITH", "JANE SMITH"), List.of())), 2));
        mvc.perform(json(post(PATH + "/AR-ledger?size=10&page=1"), body).session(session))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"creationTime\":\"2026-01-10 10:22:33\",\"organizationId\":\"AGN11\","
                        + "\"organizationName\":\"Nile\",\"spPnr\":\"P1\",\"airlinePnr\":\"A1\",\"bookingReference\":\"FB1\","
                        + "\"supplierName\":\"Amadeus\",\"iataName\":\"IATA\",\"orderId\":\"ORD1\",\"type\":\"Flight\","
                        + "\"creditAmount\":250.500,\"debitAmount\":0.000,\"runningBalance\":-1750.500,\"currency\":\"EGP\","
                        + "\"passengers\":[\"JOHN SMITH\",\"JANE SMITH\"],\"tickets\":[]}],\"total\":2}"));
        when(ledger.search(any(), any(), eq(0), eq(10))).thenThrow(new LegacyMessageException(400, "Invalid pagination values."));
        mvc.perform(json(post(PATH + "/AR-ledger?size=10&page=0"), body).session(session))
                .andExpect(status().isBadRequest()).andExpect(content().string("{\"message\":\"Invalid pagination values.\"}"));
        mvc.perform(json(post(PATH + "/AR-ledger"), "{\"invoiceFromDate\":\"2026-01-01\",\"invoiceToDate\":\"2026-01-31\"}")
                .session(session)).andExpect(status().isBadRequest());
        when(ledger.excel(any(), any())).thenReturn(new com.odeysys.common.excel.SimpleXlsx("x", "x", List.of("a"), List.of(10)));
        mvc.perform(json(post(PATH + "/download-AR-ledger-report-excel"), body).session(session))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"Ledger Report.xlsx\""));
    }
}
