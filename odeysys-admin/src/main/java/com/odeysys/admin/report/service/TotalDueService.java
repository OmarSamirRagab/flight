package com.odeysys.admin.report.service;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.repository.Page;
import com.odeysys.admin.report.dto.TotalDueRequest;
import com.odeysys.admin.report.dto.TotalDueRow;
import com.odeysys.admin.report.repository.ReportOwners;
import com.odeysys.admin.report.repository.TotalDueRepository;
import com.odeysys.admin.report.repository.TotalDueRepository.TotalDueRaw;
import com.odeysys.common.excel.LegacyXls;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;

/**
 * The admin total due report and its spreadsheet. Port of legacy {@code ReportsApplicationServiceCommonImpl
 * .preSearchTotalDueReport} and {@code OdeysysReportExcelBuilderAdmin}: same rows, numbers and layout.
 */
@Service
@RequiredArgsConstructor
public class TotalDueService {

    private static final DateTimeFormatter DAY_MONTH_YEAR = DateTimeFormatter.ofPattern("dd-MM-yyyy");

    private final TotalDueRepository repository;
    private final ReportScopeService scopes;

    /** Without a page (or page 0) every row comes back, as legacy. */
    public PaginatedResponse<TotalDueRow> search(AdminSessionUser user, TotalDueRequest request, Integer page, Integer size) {
        ReportOwners owners = scopes.resolve(user, request.branchIds(), request.agencyIds());
        long total = repository.count(request, owners);
        List<TotalDueRow> rows = repository.find(request, owners, Page.of(page == null ? 0 : page, size)).stream()
                .map(TotalDueService::row).toList();
        return new PaginatedResponse<>(rows, total);
    }

    /** Every matching row, whatever page the caller is on, as legacy. */
    public LegacyXls excel(AdminSessionUser user, TotalDueRequest request) {
        List<TotalDueRaw> rows = repository.find(request, scopes.resolve(user, request.branchIds(), request.agencyIds()),
                Page.of(null, null));
        LegacyXls xls = new LegacyXls("Total Due Report", 28).title(" Total Due Report ", 11, 3);
        if (rows.isEmpty()) {
            xls.row(List.of()); // legacy writes the header with the first row only
        } else {
            xls.header(List.of("Sr.NO.", "Invoice Date", "Invoice Number", "Customer Name", "Booking RefNo",
                    "Amount Payable To NDC ", "Currency ", "Branch Name", "Agency Name"));
        }
        int n = 1;
        double total = 0;
        for (TotalDueRaw raw : rows) {
            String amount = money(raw.amount());
            xls.row(Arrays.asList(n++, raw.invoiced() == null ? null : raw.invoiced().toString().substring(0, 19),
                    invoice(raw), raw.customerName(), raw.bookingReference(), amount, raw.currency(), branchName(raw),
                    raw.agencyName()));
            total += Double.parseDouble(amount);
        }
        xls.totals(9, 4, "TotalAmount", money(total));
        return xls;
    }

    private static TotalDueRow row(TotalDueRaw raw) {
        return new TotalDueRow(branchName(raw), raw.agencyName(), day(raw.invoiced()), invoice(raw), raw.customerName(),
                raw.bookingReference(), Double.valueOf(money(raw.amount())), raw.currency(), "Flight", "Retail");
    }

    /** "" for a booking without a branch, as legacy. */
    private static String branchName(TotalDueRaw raw) {
        return raw.branchId() == null || raw.branchId().isEmpty() ? "" : raw.branchName();
    }

    private static String invoice(TotalDueRaw raw) {
        return raw.invoiceNumber() == null ? "" : raw.invoiceNumber();
    }

    private static String day(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime().format(DAY_MONTH_YEAR);
    }

    /** Legacy {@code new DecimalFormat("0.000").format(x)}: half-even on the exact binary value. */
    static String money(double value) {
        return new BigDecimal(value).setScale(3, RoundingMode.HALF_EVEN).toPlainString();
    }
}
