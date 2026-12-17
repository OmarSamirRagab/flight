package com.odeysys.admin.report.service;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.repository.Page;
import com.odeysys.admin.report.dto.PnrHistoryRequest;
import com.odeysys.admin.report.dto.PnrHistoryRow;
import com.odeysys.admin.report.repository.PnrHistoryRepository;
import com.odeysys.admin.report.repository.PnrHistoryRepository.Filter;
import com.odeysys.admin.report.repository.ReportOwners;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.excel.LegacyXls;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.Date;
import java.util.List;
import java.util.stream.Stream;

/**
 * The PNR import history (legacy {@code HistoryReportApplicationServiceImpl.pnrHistoryReport},
 * {@code HistoryReportExcelApplicationServiceImpl} and {@code ExcelSheet}), scoped like the other reports.
 */
@Service
@RequiredArgsConstructor
public class PnrHistoryService {

    static final List<String> HEADERS = List.of("Branch Name", "Agency Code", "Agency Name", "Agent Name", "SPNR",
            "Supplier Name", "Import Date", "PCC ID", "Office ID");

    private final PnrHistoryRepository repository;
    private final ReportScopeService scopes;

    /** Pages count from 1; without both a page and a size above 0 every import is listed, as legacy. */
    public PaginatedResponse<PnrHistoryRow> search(AdminSessionUser user, PnrHistoryRequest request, Integer page,
                                                   Integer size) {
        Filter filter = filter(user, request);
        List<PnrHistoryRow> rows = repository.find(filter, Page.of(page == null ? 0 : page, size));
        return new PaginatedResponse<>(rows, repository.count(filter));
    }

    /** Every import as text cells under legacy's title and header (sheet "pnrHistory"). */
    public LegacyXls excel(AdminSessionUser user, PnrHistoryRequest request) {
        LegacyXls xls = new LegacyXls("pnrHistory", 10).mergedTitle(1, 8, "Pnr History Report " + new Date())
                .header(HEADERS);
        for (PnrHistoryRow row : repository.find(filter(user, request), Page.of(0, null))) {
            xls.row(Stream.of(row.branchName(), row.agencyCode(), row.agencyName(), row.agentName(), row.spPnr(),
                    row.supplierName(), row.importDate(), row.pccId(), row.officeId())
                    .map(value -> value == null ? "" : value.toString()).toList());
        }
        return xls;
    }

    private Filter filter(AdminSessionUser user, PnrHistoryRequest request) {
        List<Integer> agencies = request.agencyIds() == null ? List.of() : request.agencyIds();
        ReportOwners owners = scopes.resolve(user, request.branchIds(), agencies);
        List<Integer> branches = owners.branchIds().stream().filter(id -> id != ReportOwners.ALL_AGENCIES).toList();
        return new Filter(branches, owners.agencyIds(), day(request.invoiceFromDate()).atStartOfDay(),
                day(request.invoiceToDate()).atTime(LocalTime.of(23, 59, 59)));
    }

    private static LocalDate day(String value) {
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            // legacy let MySQL compare with the invalid day
            throw new BadRequestException("Invalid date format. Expected yyyy-MM-dd");
        }
    }
}
