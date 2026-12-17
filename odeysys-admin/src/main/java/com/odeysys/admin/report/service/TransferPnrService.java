package com.odeysys.admin.report.service;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.repository.Page;
import com.odeysys.admin.report.dto.TransferPnrRequest;
import com.odeysys.admin.report.dto.TransferPnrRow;
import com.odeysys.admin.report.repository.ReportOwners;
import com.odeysys.admin.report.repository.TransferPnrRepository;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.excel.LegacyXls;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Objects;

/**
 * The transfer PNR report and its spreadsheet (legacy {@code TransferPnrReportServiceImpl} and
 * {@code TransferPnrReportExcelBuilder}), scoped like the other reports.
 */
@Service
@RequiredArgsConstructor
public class TransferPnrService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd-MM-yyyy");

    private final TransferPnrRepository repository;
    private final ReportScopeService scopes;

    /** Pages count from 1; a missing page is the first and a missing size 10, as legacy. */
    public PaginatedResponse<TransferPnrRow> search(AdminSessionUser user, TransferPnrRequest request, Integer page,
                                                    Integer size) {
        ReportOwners owners = owners(user, request);
        LocalDate from = day(request.fromDate());
        LocalDate to = day(request.toDate());
        Page part = Page.of(page == null || page < 1 ? 1 : page, size == null || size < 1 ? 10 : size);
        return new PaginatedResponse<>(repository.find(owners, from, to, part), repository.count(owners, from, to));
    }

    public LegacyXls excel(AdminSessionUser user, TransferPnrRequest request) {
        List<TransferPnrRow> rows = repository.find(owners(user, request), day(request.fromDate()), day(request.toDate()),
                Page.of(0, null));
        LegacyXls xls = new LegacyXls("Transfer Pnr Report", 22).title("Transfer Pnr Report", 25, 1)
                .header(List.of("ID", "Booking Reference", "Pnr Number", "From Agency Code", "From Agency Name",
                        "To Agency Code", "To Agency Name", "Transfer Status", "Created By", "Timestamp"));
        int n = 1;
        for (TransferPnrRow row : rows) {
            xls.row(List.of("#" + n++, text(row.bookingRef()), text(row.pnrNumber()), text(row.sourceAgencyCode()),
                    text(row.sourceAgencyName()), text(row.targetAgencyCode()), text(row.targetAgencyName()),
                    text(row.transferStatus()), text(row.createdBy()), text(row.transferTime())));
        }
        return xls;
    }

    /** No agency means every agency of the branches (legacy failed with 500 unless the user was limited to branches). */
    private ReportOwners owners(AdminSessionUser user, TransferPnrRequest request) {
        List<Integer> agencies = request.agencyIds() == null || request.agencyIds().isEmpty()
                ? List.of(ReportOwners.ALL_AGENCIES) : request.agencyIds();
        return scopes.resolve(user, request.branchIds(), agencies);
    }

    private static LocalDate day(String value) {
        try {
            return LocalDate.parse(value, DAY);
        } catch (DateTimeParseException e) {
            throw new BadRequestException(TransferPnrRequest.BAD_DAY);
        }
    }

    private static String text(String value) {
        return Objects.requireNonNullElse(value, "");
    }
}
