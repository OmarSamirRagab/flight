package com.odeysys.admin.report.service;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.report.dto.LedgerRequest;
import com.odeysys.admin.report.dto.LedgerRow;
import com.odeysys.admin.report.repository.LedgerRepository;
import com.odeysys.admin.report.repository.LedgerRepository.Line;
import com.odeysys.admin.report.repository.LedgerRepository.Result;
import com.odeysys.admin.report.repository.ReportOwners;
import com.odeysys.admin.report.repository.ReportScopeRepository;
import com.odeysys.common.error.exception.ForbiddenException;
import com.odeysys.common.error.legacy.LegacyMessageException;
import com.odeysys.common.excel.SimpleXlsx;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;

/**
 * The AR ledger (legacy {@code LedgerReportServiceImpl} and {@code ExcelReportGenerator}): legacy's checks and messages,
 * then legacy's procedures; scoped like the other reports.
 */
@Service
@RequiredArgsConstructor
public class LedgerService {

    static final String BAD_PAGE = "Invalid pagination values.";
    static final String BAD_BRANCH = "Invalid branch id value.";
    static final String BAD_AGENCY = "Invalid agency id value.";
    static final String NO_ORGANIZATION = "Invalid branch id or agency id.";
    static final String TOO_LONG =
            "The difference between the 'Invoice From Date' and the 'Invoice To Date' should not exceed %d days.";
    static final List<String> HEADERS = List.of("Creation Time", "Organization Name", "Organization Code", "SP PNR",
            "Airline PNR", "Order ID", "Booking Reference", "Supplier Name", "IATA Name", "Type", "Passengers Names",
            "Tickets Numbers", "Credit Amount", "Debit Amount", "Running Balance", "Currency");
    static final List<Integer> WIDTHS = List.of(20, 20, 20, 20, 20, 35, 20, 20, 20, 20, 20, 20, 20, 20, 20, 20);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("uuuu-MM-dd")
            .withResolverStyle(ResolverStyle.STRICT);
    private static final int ALL = ReportOwners.ALL_AGENCIES;

    private final LedgerRepository repository;
    private final ReportScopeService scopes;
    private final ReportScopeRepository scopeRepository;

    /** Pages count from 1; give both a page and a size above 0, or neither for every line. */
    public PaginatedResponse<LedgerRow> search(AdminSessionUser user, LedgerRequest request, Integer page, Integer size) {
        if (!(page == null && size == null || page != null && size != null && page > 0 && size > 0)) {
            throw bad(BAD_PAGE);
        }
        Result result = run(user, request, page == null ? LedgerRepository.ALL : size,
                page == null ? LedgerRepository.ALL : size * (page - 1));
        return new PaginatedResponse<>(result.lines().stream().map(LedgerService::row).toList(), result.total());
    }

    /** Every line in legacy's "Ledger Report" sheet, passengers and tickets as the procedure joined them. */
    public SimpleXlsx excel(AdminSessionUser user, LedgerRequest request) {
        SimpleXlsx xlsx = new SimpleXlsx("Ledger Report", "Ledger Report", HEADERS, WIDTHS);
        for (Line line : run(user, request, LedgerRepository.ALL, LedgerRepository.ALL).lines()) {
            xlsx.row(Arrays.asList(line.creationTime(), line.organizationName(), line.organizationId(), line.spPnr(),
                    line.airlinePnr(), line.orderId(), line.bookingReference(), line.supplier(), line.iataName(),
                    line.type(), line.passengers(), line.tickets(), line.credit(), line.debit(), line.runningBalance(),
                    line.currency()));
        }
        return xlsx;
    }

    private Result run(AdminSessionUser user, LedgerRequest request, int limit, int offset) {
        int branch = request.branchId();
        Integer agency = request.agencyId();
        if (branch <= 0 && branch != ALL) {
            throw bad(BAD_BRANCH);
        }
        if (agency != null && agency <= 0 && agency != ALL) {
            throw bad(BAD_AGENCY);
        }
        LocalDate from = day(request.invoiceFromDate());
        LocalDate to = day(request.invoiceToDate());
        int maxDays = branch == ALL ? 1 : agency != null && agency == ALL ? 5 : 60;
        if (to.isBefore(from) || ChronoUnit.DAYS.between(from, to) + 1 > maxDays) {
            throw bad(String.format(TOO_LONG, maxDays));
        }
        LocalDateTime start = from.atStartOfDay();
        LocalDateTime end = to.atTime(LocalTime.of(23, 59, 59));
        if (branch == ALL) {
            // every organization: only for users not limited to branches (legacy did not check)
            if (!scopes.resolve(user, List.of(ALL), List.of(ALL)).branchIds().contains(ALL)) {
                throw new ForbiddenException(ReportScopeService.NOT_AUTHORIZED);
            }
            return repository.allOrganizations(start, end, limit, offset);
        }
        scopes.resolve(user, List.of(branch), agency == null ? List.of() : List.of(agency));
        String branchCode = code(branch, 2);
        if (agency != null && agency == ALL) {
            return repository.branchAgencies(branchCode, start, end, limit, offset);
        }
        return repository.organization(agency == null ? branchCode : code(agency, 3), start, end, limit, offset);
    }

    /** Legacy found only organizations with a user; here any organization of the group. */
    private String code(int groupId, int type) {
        List<String> codes = scopeRepository.findOrganizationCodes(List.of(groupId), type);
        if (codes.isEmpty()) {
            throw bad(NO_ORGANIZATION);
        }
        return codes.getFirst();
    }

    static LedgerRow row(Line line) {
        return new LedgerRow(line.creationTime(), line.organizationId(), line.organizationName(), line.spPnr(),
                line.airlinePnr(), line.bookingReference(), line.supplier(), line.iataName(), line.orderId(), line.type(),
                line.credit(), line.debit(), line.runningBalance(), line.currency(), split(line.passengers()),
                split(line.tickets()));
    }

    /** Legacy's {@code splitByDash}: none for null or "", else {@code String.split("-")}. */
    static List<String> split(String value) {
        return value == null || value.isEmpty() ? List.of() : List.of(value.split("-"));
    }

    private static LocalDate day(String value) {
        try {
            return LocalDate.parse(value, DAY);
        } catch (DateTimeParseException e) {
            throw bad(LedgerRequest.BAD_DATE);
        }
    }

    private static LegacyMessageException bad(String message) {
        return new LegacyMessageException(400, message);
    }
}
