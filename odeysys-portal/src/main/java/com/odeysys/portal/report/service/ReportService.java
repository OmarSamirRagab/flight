package com.odeysys.portal.report.service;

import com.odeysys.common.web.PaginatedResponse;
import com.odeysys.portal.auth.model.AgentRoles;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.report.dto.BookingReportRequest;
import com.odeysys.portal.report.dto.BookingReportRow;
import com.odeysys.portal.report.dto.SalesPage;
import com.odeysys.portal.report.dto.SalesReportRequest;
import com.odeysys.portal.report.dto.SalesReportRow;
import com.odeysys.portal.report.dto.StatementPage;
import com.odeysys.portal.report.dto.StatementReportRequest;
import com.odeysys.portal.report.dto.StatementRow;
import com.odeysys.portal.report.dto.TotalDueRequest;
import com.odeysys.portal.report.dto.TotalDueRow;
import com.odeysys.portal.report.model.BookingData;
import com.odeysys.portal.report.model.Paging;
import com.odeysys.portal.report.model.SalesData;
import com.odeysys.portal.report.model.StatementData;
import com.odeysys.portal.report.model.TotalDueData;
import com.odeysys.portal.report.repository.ReportRepository;
import com.odeysys.portal.report.repository.ReportRepository.StatementRaw;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * The agent's reports. Port of legacy {@code BookingReportApplicationService}, {@code SalesReportsApplicationService},
 * {@code StatementReportApplicationService} and {@code ReportsApplicationServiceCommonImpl} (same tables, filters,
 * visibility and number formats). Every filter is a bound parameter (legacy concatenated all of them). An
 * {@code agentId} filter is honoured only for staff of the caller's agency, and plain agents only see their own data.
 */
@Service
@RequiredArgsConstructor
public class ReportService {

    private static final DateTimeFormatter DAY_MONTH_YEAR = DateTimeFormatter.ofPattern("dd-MM-yyyy");

    private final ReportRepository repository;

    // ================================================================ booking report

    public PaginatedResponse<BookingReportRow> bookingReport(PortalSessionUser user, BookingReportRequest request, Paging paging) {
        int reportUser = reportUser(user, request.agentId());
        Long total = repository.countBookings(user.getAgencyCode(), reportUser, request);
        return new PaginatedResponse<>(bookingRows(user, reportUser, request, paging).stream().map(BookingData::row).toList(),
                total == null ? 0 : total);
    }

    public List<BookingData> bookingReportAll(PortalSessionUser user, BookingReportRequest request) {
        return bookingRows(user, reportUser(user, request.agentId()), request, Paging.none());
    }

    private List<BookingData> bookingRows(PortalSessionUser user, int reportUser, BookingReportRequest request,
                                          Paging paging) {
        return repository.findBookings(user.getAgencyCode(), reportUser, request, paging).stream()
                .map(raw -> new BookingData(new BookingReportRow(raw.bookingRefNo(), raw.orderId(), raw.invoiceNo(),
                        raw.clientName(), day(raw.created()), day(raw.tripStart()), raw.noOfPax(), raw.agentName(),
                        raw.status()), raw.customerType(), raw.created(), raw.tripStart()))
                .toList();
    }

    // ================================================================ sales report

    public SalesPage salesReport(PortalSessionUser user, SalesReportRequest request, Paging paging) {
        Integer agent = salesAgent(user, request);
        Long total = repository.countSales(user.getAgencyCode(), agent, request);
        List<SalesData> rows = salesRows(user, agent, request, paging);
        double pageTotal = rows.stream().mapToDouble(SalesData::sales).sum();
        return new SalesPage(rows.stream().map(SalesData::row).toList(), total == null ? 0 : total, round3(pageTotal));
    }

    public List<SalesData> salesReportAll(PortalSessionUser user, SalesReportRequest request) {
        return salesRows(user, salesAgent(user, request), request, Paging.none());
    }

    /** Agency admins see the whole agency (or one agent of it); plain agents their own sales. */
    private Integer salesAgent(PortalSessionUser user, SalesReportRequest request) {
        return AgentRoles.isPlainAgent(user) ? Integer.valueOf(user.getUserId())
                : (request.agentId() != null && request.agentId() > 0 && isOwnStaff(user, request.agentId()) ? request.agentId() : null);
    }

    private List<SalesData> salesRows(PortalSessionUser user, Integer agent, SalesReportRequest request,
                                      Paging paging) {
        boolean admin = !AgentRoles.isPlainAgent(user);
        return repository.findSales(user.getAgencyCode(), agent, request, paging).stream()
                .map(raw -> new SalesData(new SalesReportRow(raw.customerName(), day(raw.paid()), raw.transactionId(),
                        raw.invoiceNumber(), raw.supplierName(),
                        admin ? raw.agentName() : null, admin ? round3(raw.payable()) : null,
                        admin ? round3(raw.markup()) : null, admin ? round3(raw.sales()) : null),
                        raw.paid(), raw.currency(), raw.payable(), raw.markup(), raw.sales()))
                .toList();
    }

    // ================================================================ statement report

    public StatementPage statementReport(PortalSessionUser user, StatementReportRequest request, Paging paging) {
        Long total = repository.countStatement(user.getAgencyCode(), request);
        String lastModTime = repository.findStatementLastModTime();
        return new StatementPage(statementRows(user, request, paging).stream().map(StatementData::row).toList(),
                total == null ? 0 : total, lastModTime);
    }

    public List<StatementData> statementReportAll(PortalSessionUser user, StatementReportRequest request) {
        return statementRows(user, request, Paging.none());
    }

    private List<StatementData> statementRows(PortalSessionUser user, StatementReportRequest request, Paging paging) {
        SimpleDateFormat issueFormat = new SimpleDateFormat("dd-M-yyyy hh:mm:ss");
        List<StatementData> rows = new ArrayList<>();
        for (StatementRaw raw : repository.findStatement(user.getAgencyCode(), request, paging)) {
            Timestamp issued = raw.issued();
            float amount = raw.amount();
            int type = raw.type();
            // Legacy: type 0 is a debit (credit null); any other type is a credit (debit 0.0).
            Double debit = type == 0 ? asDouble(amount) : 0.0;
            Double credit = type == 0 ? null : asDouble(amount);
            StatementRow row = new StatementRow(rows.size() + 1, raw.branchName(), raw.agencyName(),
                    raw.productName(), issued == null ? null : issueFormat.format(issued), raw.paxName(),
                    raw.pnr(), raw.ticketNumber(), raw.status(), raw.transactionId(), raw.initiatedBy(),
                    raw.route(), parseOrNull(raw.totalPayable()), parseOrZero(raw.discount()),
                    raw.walletBalance() == null ? null : asDouble(raw.walletBalance()), raw.airlineCode(), debit, credit);
            rows.add(new StatementData(row, issued, raw.orgId(), amount, type));
        }
        return rows;
    }

    // ================================================================ total due report

    public PaginatedResponse<TotalDueRow> totalDueReport(PortalSessionUser user, TotalDueRequest request, Paging paging) {
        Long total = repository.countTotalDue(user.getAgencyCode(), user.getUserId(), request);
        return new PaginatedResponse<>(totalDueRows(user, request, paging).stream().map(TotalDueData::row).toList(),
                total == null ? 0 : total);
    }

    public List<TotalDueData> totalDueReportAll(PortalSessionUser user, TotalDueRequest request) {
        return totalDueRows(user, request, Paging.none());
    }

    private List<TotalDueData> totalDueRows(PortalSessionUser user, TotalDueRequest request, Paging paging) {
        return repository.findTotalDue(user.getAgencyCode(), user.getUserId(), request, paging).stream()
                .map(raw -> {
                    String branchId = raw.branchId();
                    String invoice = raw.invoiceNumber();
                    return new TotalDueData(new TotalDueRow(
                            branchId == null || branchId.isBlank() ? "" : user.getBranchName(), user.getAgencyName(),
                            day(raw.invoiced()), invoice == null ? "" : invoice, raw.customerName(),
                            raw.bookingReference(), round3(raw.amount()), raw.currency(), "Flight", "Retail"),
                            raw.invoiced(), raw.amount());
                })
                .toList();
    }

    // ================================================================ helpers

    /** The agent a report is for: a requested colleague (admins only, same agency) or the caller. */
    private int reportUser(PortalSessionUser user, Integer agentId) {
        if (agentId != null && agentId > 0 && !AgentRoles.isPlainAgent(user) && isOwnStaff(user, agentId)) {
            return agentId;
        }
        return user.getUserId();
    }

    private boolean isOwnStaff(PortalSessionUser user, int agentId) {
        Integer count = repository.countStaff(agentId, Integer.parseInt(user.getAgentId()));
        return count != null && count > 0;
    }

    private static String day(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime().format(DAY_MONTH_YEAR);
    }

    /** Legacy {@code Double.valueOf(new DecimalFormat("0.000").format(x))}. */
    static Double round3(double value) {
        return BigDecimal.valueOf(value).setScale(3, RoundingMode.HALF_EVEN).doubleValue();
    }

    /** Legacy {@code Double.parseDouble(String.valueOf(float))}: the float's shortest decimal form. */
    private static Double asDouble(float value) {
        return Double.parseDouble(String.valueOf(value));
    }

    private static Double parseOrNull(String value) {
        try {
            return value == null || value.isBlank() ? null : Double.valueOf(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static double parseOrZero(String value) {
        Double parsed = parseOrNull(value);
        return parsed == null ? 0.0 : parsed;
    }
}
