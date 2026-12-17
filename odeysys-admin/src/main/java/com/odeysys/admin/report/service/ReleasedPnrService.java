package com.odeysys.admin.report.service;

import com.odeysys.admin.common.repository.Page;
import com.odeysys.admin.report.dto.ReleasedPnrRow;
import com.odeysys.admin.report.repository.ReleasedPnrRepository;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.excel.LegacyXls;
import com.odeysys.common.web.PaginatedResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * The released PNR report and its spreadsheet (legacy {@code ReleasePNRApplicationServiceImpl} and
 * {@code ReleasedPnrHistoryExcelBuilder}). As in legacy it is not limited to the user's branches.
 */
@Service
public class ReleasedPnrService {

    public static final String RANGE_TOO_LONG = "Date range should be less than 60 days";
    private static final DateTimeFormatter DAY_FIRST = DateTimeFormatter.ofPattern("dd-MM-yyyy");

    private final ReleasedPnrRepository repository;
    private final Clock clock;

    @Autowired
    public ReleasedPnrService(ReleasedPnrRepository repository) {
        this(repository, Clock.systemDefaultZone());
    }

    /** With the clock that dates the spreadsheet's title. */
    public ReleasedPnrService(ReleasedPnrRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /** Pages count from 1; page 0 (the default) gives every row, and a page without size holds 10 rows, as legacy. */
    public PaginatedResponse<ReleasedPnrRow> search(String from, String to, String orderId, String bookingRef, int page,
                                                    int size) {
        LocalDate start = day(from);
        LocalDate end = day(to);
        checkRange(start, end);
        Page part = Page.of(page, size > 0 ? size : 10);
        return new PaginatedResponse<>(repository.find(start, end, orderId, bookingRef, part),
                repository.count(start, end, orderId, bookingRef));
    }

    /** Every match, whatever page was asked for (legacy kept the page when an order or booking was given). */
    public LegacyXls excel(String from, String to, String orderId, String bookingRef) {
        LocalDate start = day(from);
        LocalDate end = day(to);
        checkRange(start, end);
        List<ReleasedPnrRow> rows = repository.find(start, end, orderId, bookingRef, Page.of(0, null));
        LegacyXls xls = new LegacyXls("Released Pnr History", 10)
                .titleAt(1, "Released Pnr History" + LocalDate.now(clock), 11, 2)
                .greenHeader(List.of("Username", "Order ID", "FB Booking Ref ID", "Supplier Name", "Supplier PNR",
                        "Branch Name", "Agency Name", "Service Type", "Released Time"));
        for (ReleasedPnrRow row : rows) {
            // legacy wrote every value as text, null as "null"
            xls.row(List.of(String.valueOf(row.userName()), String.valueOf(row.orderId()), String.valueOf(row.fbBookingRef()),
                    String.valueOf(row.supplierName()), String.valueOf(row.supplierPNR()), String.valueOf(row.branchName()),
                    String.valueOf(row.agencyName()), String.valueOf(row.serviceType()), row.releasedTime()));
        }
        return xls;
    }

    /** yyyy-MM-dd or dd-MM-yyyy, as legacy (which then put a dd-MM-yyyy day in the SQL as typed and found nothing). */
    private LocalDate day(String value) {
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            try {
                return LocalDate.parse(value, DAY_FIRST);
            } catch (DateTimeParseException again) {
                throw new BadRequestException("Invalid date format: " + value);
            }
        }
    }

    /** 60 days at most between the two, as legacy; an end before the start finds nothing. */
    private static void checkRange(LocalDate start, LocalDate end) {
        if (ChronoUnit.DAYS.between(start, end) > 60) {
            throw new ConflictException(RANGE_TOO_LONG);
        }
    }
}
