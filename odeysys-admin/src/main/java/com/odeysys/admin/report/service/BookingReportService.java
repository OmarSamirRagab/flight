package com.odeysys.admin.report.service;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.repository.Page;
import com.odeysys.admin.report.dto.BookingReportRequest;
import com.odeysys.admin.report.dto.BookingReportRow;
import com.odeysys.admin.report.repository.BookingReportRepository;
import com.odeysys.admin.report.repository.BookingReportRepository.BookingRaw;
import com.odeysys.admin.report.repository.ReportOwners;
import com.odeysys.common.excel.LegacyXls;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * The admin booking report and its spreadsheet. Port of legacy {@code ReportsApplicationServiceImpl.bookReport},
 * {@code SearchBookingReportResult.getPaginatedResponse} and {@code BookingReportSheetBuilder}.
 */
@Service
@RequiredArgsConstructor
public class BookingReportService {

    private static final int FLIGHT = 0;
    private static final int RETAIL = 1;

    private final BookingReportRepository repository;
    private final ReportScopeService scopes;

    /** Pages count from 1; without a size every row comes back. */
    public PaginatedResponse<BookingReportRow> search(AdminSessionUser user, BookingReportRequest request, Integer page,
                                                      Integer size) {
        ReportOwners owners = scopes.resolve(user, request.branchIds(), request.agencyIds());
        boolean ownBookings = owners.agencyIds().isEmpty();
        long total = repository.count(request, owners);
        List<BookingReportRow> rows = repository.find(request, owners, Page.of(page == null ? 1 : page, size)).stream()
                .map(raw -> row(raw, ownBookings)).toList();
        return new PaginatedResponse<>(rows, total);
    }

    public LegacyXls excel(AdminSessionUser user, BookingReportRequest request) {
        ReportOwners owners = scopes.resolve(user, request.branchIds(), request.agencyIds());
        List<BookingRaw> rows = repository.find(request, owners, Page.of(0, null));
        LegacyXls xls = new LegacyXls("Booking Report", 20);
        if (rows.isEmpty()) {
            xls.row(List.of()).row(List.of()); // legacy has no title without rows
        } else {
            xls.title("Booking Report For Flight", 13, 1);
        }
        xls.header(List.of("S.No", "Booking Ref No", "Invoice No", "Client/ Passenger Name", "Booking Date", "Client Type",
                "Trip Start Date", "No of Pax", "Agent Name", "Status", "Product Type", "Agency Name", "Branch Name"));
        int n = 1;
        for (BookingRaw raw : rows) {
            xls.row(Arrays.asList(n++, raw.bookingRefNo(), raw.invoiceNo(), raw.clientName(), isoDay(raw.created()),
                    "Retail", isoDay(raw.tripStart()), raw.pax() == null ? 0 : raw.pax(), raw.agentName(), raw.status(),
                    "Flight", agencyCodeAndName(raw), raw.branchName()));
        }
        return xls;
    }

    /** Legacy names the agency only when agencies were asked for, "" when it has none; the branch is "" when unknown. */
    private static BookingReportRow row(BookingRaw raw, boolean ownBookings) {
        String agency = ownBookings ? null : Objects.requireNonNullElse(raw.agencyName(), "");
        return new BookingReportRow(Objects.requireNonNullElse(raw.branchName(), ""), agency, raw.bookingRefNo(),
                raw.invoiceNo(), raw.clientName(), text(raw.created()), text(raw.tripStart()), raw.pax() == null ? 0 : raw.pax(),
                raw.agentName(), raw.status(), FLIGHT, RETAIL, raw.orderId());
    }

    /** Legacy wrote the agency code and name; parts that are missing are left out (legacy wrote "null"). */
    private static String agencyCodeAndName(BookingRaw raw) {
        List<String> parts = new ArrayList<>();
        if (raw.agencyId() != null && !"null".equals(raw.agencyId())) {
            parts.add(raw.agencyId());
        }
        if (raw.agencyName() != null) {
            parts.add(raw.agencyName());
        }
        return String.join(" ", parts);
    }

    /** Legacy {@code Timestamp.toString()}, such as "2026-01-10 10:00:00.0". */
    private static String text(Timestamp time) {
        return time == null ? null : time.toString();
    }

    private static String isoDay(Timestamp time) {
        return time == null ? "" : time.toLocalDateTime().toLocalDate().toString();
    }
}
