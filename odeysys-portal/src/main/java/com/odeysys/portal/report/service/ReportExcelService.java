package com.odeysys.portal.report.service;

import com.odeysys.portal.auth.model.AgentRoles;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.report.dto.BookingReportRequest;
import com.odeysys.portal.report.dto.BookingReportRow;
import com.odeysys.portal.report.dto.SalesReportRequest;
import com.odeysys.portal.report.dto.StatementReportRequest;
import com.odeysys.portal.report.dto.TotalDueRequest;
import com.odeysys.portal.report.dto.TotalDueRow;
import com.odeysys.portal.report.excel.LegacyXls;
import com.odeysys.portal.report.model.BookingData;
import com.odeysys.portal.report.model.SalesData;
import com.odeysys.portal.report.model.StatementData;
import com.odeysys.portal.report.model.TotalDueData;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The report spreadsheets, in the legacy layout (sheet, title, headers, totals). Unlike legacy, an empty result gives
 * a spreadsheet with just the headers instead of a server error, and the booking report's "Booking Date" column is
 * filled (legacy always left it empty). The controller writes the returned workbook to the response.
 */
@Service
@RequiredArgsConstructor
public class ReportExcelService {

    private final ReportService reports;

    public LegacyXls bookingReport(PortalSessionUser user, BookingReportRequest request) {
        LegacyXls xls = new LegacyXls("Booking Report", 20)
                .title("Booking Report For Flight", 13, 1)
                .header(List.of("S.No", "Booking Ref No", "Invoice No", "Client/ Passenger Name", "Booking Date",
                        "Client Type", "Trip Start Date", "No of Pax", "Agent Name", "Status", "Product Type",
                        "Agency Name", "Branch Name"));
        int n = 1;
        for (BookingData data : reports.bookingReportAll(user, request)) {
            BookingReportRow row = data.row();
            xls.row(Arrays.asList(n++, row.bookingRefNo(), row.invoiceNo(), row.clientName(), isoDay(data.bookingTime()),
                    "0".equals(data.customerType()) ? "Retail" : "Corporate", isoDay(data.tripStart()), row.noOfPax(),
                    row.agentName(), row.status(), "Flight", user.getAgencyName(), user.getBranchName()));
        }
        return xls;
    }

    public LegacyXls salesReport(PortalSessionUser user, SalesReportRequest request) {
        boolean admin = !AgentRoles.isPlainAgent(user);
        List<String> headers = new ArrayList<>(List.of("Sr.NO.", "Customer Name", "Date of Txn", "TXN Number",
                "Supplier", "Product Type", "Invoice Number", "Agency Name", "Branch Name"));
        if (admin) {
            headers.addAll(List.of("Agent Name", "Payable To NDC ", "Total Markup", "Sales Amount", "Currency"));
        }
        LegacyXls xls = new LegacyXls("Sales Report", 18).title(" Sales Report ", 14, 3).header(headers);
        int n = 1;
        double total = 0;
        for (SalesData data : reports.salesReportAll(user, request)) {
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
        return xls;
    }

    public LegacyXls statementReport(PortalSessionUser user, StatementReportRequest request) {
        LegacyXls xls = new LegacyXls("Statement Report", 18).title(" Statement Report ", 14, 3)
                .header(List.of("Sr.No.", "Branch Name", "Agency Name", "Organization Code", "Product Name",
                        "Date of issue", "Passenger Name / Room No.", "Pnr Number", "Ticket Number",
                        "Transaction Status", "Transaction ID", "Initiated By", "Route", "Total Payable", "Discount",
                        "Transaction Amount Debit", "Transaction Amount Credit", "Wallet Balance", "Airline Code"));
        int n = 1;
        for (StatementData data : reports.statementReportAll(user, request)) {
            var row = data.row();
            xls.row(Arrays.asList(String.valueOf(n++), row.branchName(), row.agencyName(), null, row.productName(),
                    row.dateOfIssue(), row.passengerName(), row.pnr(), row.ticketNumber(), row.transactionStatus(),
                    row.transactionId(), row.initiatedBy(), row.route(),
                    row.totalPayable() == null ? null : String.valueOf(row.totalPayable()), row.discount(),
                    row.transactionAmountDebit() == null ? 0 : row.transactionAmountDebit(),
                    row.transactionAmountCredit() == null ? 0 : row.transactionAmountCredit(),
                    row.walletBalance() == null ? "0" : String.valueOf(row.walletBalance()), row.airlineCode()));
        }
        return xls;
    }

    public LegacyXls totalDueReport(PortalSessionUser user, TotalDueRequest request) {
        LegacyXls xls = new LegacyXls("NDC Report", 28).title(" NDCReport ", 13, 3)
                .header(List.of("Sr.NO.", "Product Type", "Invoice Date", "Invoice Number", "Customer Name",
                        "Booking RefNo", "Customer Type", "Amount Payable To NDC ", "Currency ", "Agency Name",
                        "Branch Name"));
        int n = 1;
        double total = 0;
        for (TotalDueData data : reports.totalDueReportAll(user, request)) {
            TotalDueRow row = data.row();
            xls.row(Arrays.asList(n++, "Flight",
                    data.invoiceTime() == null ? null : data.invoiceTime().toString().substring(0, 19),
                    row.invoiceNumber(), row.customerName(), row.bookingReference(), "Retail", money(data.amount()),
                    row.currency(), row.agencyName(), row.branchName()));
            total += data.amount();
        }
        xls.totals(11, 6, "TotalAmount", money(total));
        return xls;
    }

    /** Legacy {@code DecimalFormat("0.000")}, written as text. */
    private static String money(double value) {
        return BigDecimal.valueOf(value).setScale(3, RoundingMode.HALF_EVEN).toPlainString();
    }

    private static String isoDay(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime().toLocalDate().toString();
    }
}
