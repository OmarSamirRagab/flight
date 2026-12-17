package com.odeysys.admin.report.service;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.report.dto.SalesPage;
import com.odeysys.admin.report.dto.SalesRequest;
import com.odeysys.admin.report.dto.SalesRow;
import com.odeysys.admin.report.repository.ReportOwners;
import com.odeysys.admin.report.repository.SalesRepository;
import com.odeysys.admin.report.repository.SalesRepository.SalesRaw;
import com.odeysys.common.excel.LegacyXls;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;

/**
 * The admin sales report and its spreadsheet. Port of legacy {@code ReportsApplicationServiceImpl.searchSalesReport},
 * {@code SearchSalesReportResult.getPaginatedResponse} and {@code SaleReportExcelBuilderAdmin}: every row is read, the
 * page is cut from them and the total amount covers all of them, as legacy.
 */
@Service
@RequiredArgsConstructor
public class SalesService {

    private static final DateTimeFormatter DAY_MONTH_YEAR = DateTimeFormatter.ofPattern("dd-MM-yyyy");

    private final SalesRepository repository;
    private final ReportScopeService scopes;

    /** Without a valid page and size (both 1 or more) every row comes back, as legacy. */
    public SalesPage search(AdminSessionUser user, SalesRequest request, Integer page, Integer size) {
        List<SalesRaw> rows = rows(user, request);
        if (rows.isEmpty()) {
            return new SalesPage(List.of(), 0, 0.0);
        }
        double sales = rows.stream().mapToDouble(SalesRaw::sales).sum();
        List<SalesRaw> wanted = rows;
        if (page != null && size != null && page >= 1 && size >= 1) {
            long from = (long) (page - 1) * size;
            wanted = from < rows.size() ? rows.subList((int) from, (int) Math.min(from + size, rows.size())) : List.of();
        }
        return new SalesPage(wanted.stream().map(SalesService::row).toList(), rows.size(),
                Double.valueOf(TotalDueService.money(sales)));
    }

    public LegacyXls excel(AdminSessionUser user, SalesRequest request) {
        List<SalesRaw> rows = rows(user, request);
        LegacyXls xls = new LegacyXls("Sales Report", 18).title(" Sales Report ", 13, 3);
        if (rows.isEmpty()) {
            xls.row(List.of()); // legacy writes the header with the first row only
        } else {
            xls.header(List.of("Sr.NO.", "Customer Name", "Date of Txn", "TXN Number", "Supplier", "Invoice Number",
                    "Agency Name", "Branch Name", "Agent Name", "Payable To NDC ", "Total Markup", "Sales Amount",
                    "Currency"));
        }
        int n = 1;
        double total = 0;
        for (SalesRaw raw : rows) {
            String sales = TotalDueService.money(raw.sales());
            xls.row(Arrays.asList(n++, raw.customerName(),
                    raw.paid() == null ? null : raw.paid().toString().substring(0, 11), raw.transactionId(),
                    raw.supplierName(), invoice(raw), raw.agencyName(), branchName(raw), raw.agentName(),
                    TotalDueService.money(raw.payable()), TotalDueService.money(raw.markup()), sales, raw.currency()));
            total += Double.parseDouble(sales);
        }
        xls.totals(13, 10, "TotalAmount", TotalDueService.money(total));
        return xls;
    }

    private List<SalesRaw> rows(AdminSessionUser user, SalesRequest request) {
        ReportOwners owners = scopes.resolve(user, request.branchIds(), request.agencyIds());
        return repository.find(request, owners);
    }

    private static SalesRow row(SalesRaw raw) {
        return new SalesRow(branchName(raw), raw.agencyName(), raw.customerName(), day(raw.paid()), raw.transactionId(),
                invoice(raw), raw.supplierName(), raw.agentName(), Double.valueOf(TotalDueService.money(raw.payable())),
                Double.valueOf(TotalDueService.money(raw.markup())), Double.valueOf(TotalDueService.money(raw.sales())));
    }

    /** "" for a sale without a branch, as legacy. */
    private static String branchName(SalesRaw raw) {
        return raw.branchId() == null || raw.branchId().isEmpty() ? "" : raw.branchName();
    }

    private static String invoice(SalesRaw raw) {
        return raw.invoiceNumber() == null ? "" : raw.invoiceNumber();
    }

    private static String day(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime().format(DAY_MONTH_YEAR);
    }
}
