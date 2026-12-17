package com.odeysys.admin.report.service;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.repository.Page;
import com.odeysys.admin.report.dto.StatementPage;
import com.odeysys.admin.report.dto.StatementRequest;
import com.odeysys.admin.report.dto.StatementRow;
import com.odeysys.admin.report.repository.ReportOwners;
import com.odeysys.admin.report.repository.StatementRepository;
import com.odeysys.admin.report.repository.StatementRepository.StatementRaw;
import com.odeysys.common.excel.LegacyXls;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The admin statement report and its spreadsheet. Port of legacy {@code ReportsApplicationServiceImpl
 * .searchStatementReport}, {@code downloadStatementReportExcelSheet}, procedure {@code ZOHO_SHOW_STMT_REPORT} and
 * {@code StatementReportNewExcelBuilder}.
 */
@Service
@RequiredArgsConstructor
public class StatementService {

    /** Legacy shows nothing for a period that starts or ends before the statement table existed. */
    private static final String FIRST_DAY = "2021-06-02";
    private static final int DEFAULT_SIZE = 10;

    private final StatementRepository repository;
    private final ReportScopeService scopes;

    /** Pages count from 1 (1 when missing), 10 rows unless asked otherwise. */
    public StatementPage search(AdminSessionUser user, StatementRequest request, Integer page, Integer size) {
        ReportOwners owners = scopes.resolve(user, request.branchIds(), request.agencyIds());
        String lastModTime = repository.findLastModTime();
        if (!inStatementPeriod(request)) {
            return new StatementPage(List.of(), 0, lastModTime);
        }
        long total = repository.count(request, owners);
        Page wanted = Page.of(page == null || page < 1 ? 1 : page, size == null || size <= 0 ? DEFAULT_SIZE : size);
        List<StatementRow> rows = repository.find(request, owners, wanted).stream().map(StatementService::row).toList();
        return new StatementPage(rows, total, lastModTime);
    }

    public LegacyXls excel(AdminSessionUser user, StatementRequest request) {
        ReportOwners owners = scopes.resolve(user, request.branchIds(), request.agencyIds());
        List<StatementRaw> rows = inStatementPeriod(request) ? repository.findForExport(request, owners) : List.of();
        LegacyXls xls = new LegacyXls("Statement Report", 18).title(" Statement Report ", 14, 3);
        if (rows.isEmpty()) {
            return xls;
        }
        xls.header(List.of("Sr.No.", "Branch Name", "Agency Name", "Organization Code", "Product Name", "Date of issue",
                "Passenger Name / Room No.", "Pnr Number", "Ticket Number", "Transaction Status", "Transaction ID",
                "Initiated By", "Route", "Total Payable", "Discount", "Transaction Amount Debit",
                "Transaction Amount Credit", "Wallet Balance", "Airline Code"));
        int n = 1;
        for (ExportLine line : exportLines(rows)) {
            StatementRaw raw = line.raw();
            xls.row(Arrays.asList(String.valueOf(n++), text(raw.branchName()), text(raw.agencyName()), text(raw.orgId()),
                    text(raw.productName()), raw.issued() == null ? "" : raw.issued().toString().substring(0, 19),
                    text(raw.paxName()), text(raw.pnr()), text(raw.ticketNumber()), text(raw.status()),
                    text(raw.transactionId()), text(raw.initiatedBy()), text(raw.route()), text(raw.totalPayable()),
                    discount(raw.discount()), line.debit(), line.credit(), String.valueOf(line.walletBalance()),
                    text(raw.airlineCode())));
        }
        return xls;
    }

    /** A spreadsheet line with the amounts the legacy procedure shows. */
    record ExportLine(StatementRaw raw, double debit, double credit, double walletBalance) {
    }

    /**
     * As procedure {@code ZOHO_SHOW_STMT_REPORT}: an amount (debit for type 0, credit otherwise) and the wallet balance
     * are shown once per transaction and status, 0 on the following lines with the same transaction and status; a
     * NULL transaction, status or type compares as SQL does (never equal, never different).
     */
    static List<ExportLine> exportLines(List<StatementRaw> rows) {
        Last amount = new Last();
        Last wallet = new Last();
        List<ExportLine> lines = new ArrayList<>(rows.size());
        for (StatementRaw raw : rows) {
            Integer type = raw.type();
            double debit = amount.take(raw, type != null && type == 0) ? round2(raw.amount()) : 0;
            double credit = amount.take(raw, type != null && type != 0) ? round2(raw.amount()) : 0;
            double balance = wallet.take(raw, true) ? round2(raw.walletBalance()) : 0;
            lines.add(new ExportLine(raw, debit, credit, balance));
        }
        return lines;
    }

    /** The procedure's {@code @OLDTRANSACTIONID} and {@code @OLDSTATUS} pair. */
    private static final class Last {
        private String transactionId = "";
        private String status = "";

        /** Whether the line shows its amount, remembering it when it does. */
        boolean take(StatementRaw raw, boolean kind) {
            String transaction = raw.transactionId();
            String rowStatus = raw.status();
            if (same(transaction, transactionId) && same(rowStatus, status)) {
                return false;
            }
            if (kind && same(transaction, transactionId) && different(rowStatus, status)) {
                status = rowStatus;
                return true;
            }
            if (kind && different(transaction, transactionId)) {
                transactionId = transaction;
                status = rowStatus == null ? "" : rowStatus;
                return true;
            }
            return false;
        }

        private static boolean same(String a, String b) {
            return a != null && b != null && a.equalsIgnoreCase(b);
        }

        private static boolean different(String a, String b) {
            return a != null && b != null && !a.equalsIgnoreCase(b);
        }
    }

    /** MySQL {@code ROUND(x, 2)} of a FLOAT: {@code rint(x * 100) / 100}; NULL shows as 0. */
    static double round2(Float value) {
        return value == null ? 0 : Math.rint(value.doubleValue() * 100) / 100;
    }

    private static double discount(String value) {
        Double parsed = parse(value);
        return parsed == null ? 0 : Math.rint(parsed * 100) / 100;
    }

    private static boolean inStatementPeriod(StatementRequest request) {
        return request.invoiceFromDate().compareTo(FIRST_DAY) >= 0 && request.invoiceToDate().compareTo(FIRST_DAY) >= 0;
    }

    private static StatementRow row(StatementRaw raw) {
        int type = raw.type() == null ? 0 : raw.type();
        Double amount = raw.amount() == null ? 0.0 : asDouble(raw.amount());
        Double discount = parse(raw.discount());
        return new StatementRow(raw.branchName(), raw.agencyName(), raw.orgId(), raw.productName(), raw.paxName(),
                issued(raw.issued()), raw.pnr(), raw.ticketNumber(), raw.status(), raw.transactionId(),
                raw.initiatedBy(), raw.route(), orZero(parse(raw.totalPayable())), discount == null ? 0.0 : discount,
                type == 0 ? amount : 0.0, type == 0 ? null : amount,
                raw.walletBalance() == null ? 0.0 : asDouble(raw.walletBalance()), raw.airlineCode());
    }

    private static String issued(Timestamp time) {
        return time == null ? null : new SimpleDateFormat("dd-M-yyyy HH:mm:ss").format(time);
    }

    /** Legacy {@code Double.parseDouble(String.valueOf(float))}: the float's shortest decimal form. */
    private static Double asDouble(float value) {
        return Double.parseDouble(String.valueOf(value));
    }

    private static Double parse(String value) {
        try {
            return value == null || value.isBlank() ? null : Double.valueOf(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Double orZero(Double value) {
        return value == null ? 0.0 : value;
    }

    private static String text(String value) {
        return value == null ? "" : value;
    }
}
