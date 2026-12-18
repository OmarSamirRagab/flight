package com.odeysys.admin.report.service;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.repository.Page;
import com.odeysys.admin.report.dto.QuotationReportRequest;
import com.odeysys.admin.report.dto.QuotationReportRow;
import com.odeysys.admin.report.repository.QuotationReportRepository;
import com.odeysys.admin.report.repository.QuotationReportRepository.Filter;
import com.odeysys.admin.report.repository.QuotationReportRepository.QuoteRaw;
import com.odeysys.admin.report.repository.ReportOwners;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.excel.LegacyXls;
import com.odeysys.common.quotation.serial.LegacySerialReader;
import com.odeysys.common.quotation.serial.LegacySerialReader.Obj;
import com.odeysys.common.web.PaginatedResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The admin quotation report and its spreadsheet (legacy {@code ReportsApplicationServiceImpl.quotationReport},
 * {@code QuotationController.quotationSearchResult} and {@code QuoteReportExcelBuilder}), scoped like the other reports.
 */
@Slf4j
@Service
public class QuotationReportService {

    public static final String BAD_DAY = "Invalid date format. Expected MM/dd/yyyy";
    private static final DateTimeFormatter US_DAY = DateTimeFormatter.ofPattern("MM/dd/yyyy");
    /** Quote types whose flight widget legacy read: flight, flight + hotel and 24. */
    private static final Set<Integer> FLIGHT_TYPES = Set.of(0, 9, 24);
    private static final Map<Integer, String> PRODUCTS = Map.of(0, "Flight", 1, "Hotel", 2, "Car", 3, "Insurance",
            9, "Flight+Hotel", 11, "Flight+Insurance");
    private static final Map<Integer, String> STATUSES = Map.of(0, "Open", 1, "Booked", 2, "Rejected", 3, "Expired");

    private final QuotationReportRepository repository;
    private final ReportScopeService scopes;
    private final Clock clock;

    @Autowired
    public QuotationReportService(QuotationReportRepository repository, ReportScopeService scopes) {
        this(repository, scopes, Clock.systemDefaultZone());
    }

    /** With the clock that says which day is today. */
    public QuotationReportService(QuotationReportRepository repository, ReportScopeService scopes, Clock clock) {
        this.repository = repository;
        this.scopes = scopes;
        this.clock = clock;
    }

    /** Pages count from 1; without a page every quote comes back, and a page without size holds 10, as legacy. */
    public PaginatedResponse<QuotationReportRow> search(AdminSessionUser user, QuotationReportRequest request, Integer page,
                                                        Integer size) {
        Filter filter = filter(user, request);
        Page part = Page.of(page == null ? 0 : page, size == null || size <= 0 ? 10 : size);
        List<QuotationReportRow> rows = repository.find(request, filter, part).stream().map(this::row).toList();
        return new PaginatedResponse<>(rows, repository.count(request, filter));
    }

    public LegacyXls excel(AdminSessionUser user, QuotationReportRequest request) {
        return sheet(repository.find(request, filter(user, request), Page.of(0, null)));
    }

    /** The quote spreadsheet, the same for the report and for My Quotes; without quotes it has only its title. */
    public static LegacyXls sheet(List<QuoteRaw> rows) {
        LegacyXls xls = new LegacyXls("Quote Report", 18).title(" Quote Report ", 11, 3);
        if (!rows.isEmpty()) {
            xls.header(List.of("Sn No.", "Quote No.", "Client/ Passenger Name", "Email Id", "Product Type", "Date Created",
                    "Agent Name", "Status", "Travel Date"));
        }
        int n = 1;
        for (QuoteRaw raw : rows) {
            xls.row(Arrays.asList(n++, raw.quotationId(), raw.clientName(), raw.email(), PRODUCTS.getOrDefault(raw.type(), ""),
                    isoDay(raw.created()), raw.agencyName(), raw.status() == null ? "" : STATUSES.getOrDefault(raw.status(), ""),
                    isoDay(raw.travel())));
        }
        return xls;
    }

    private Filter filter(AdminSessionUser user, QuotationReportRequest request) {
        List<Integer> agencies = request.agencyIds() == null ? List.of() : request.agencyIds();
        ReportOwners owners = scopes.resolve(user, List.of(request.branchId()), agencies);
        LocalDate today = LocalDate.now(clock);
        LocalDate from = day(request.fromDate());
        LocalDate to = day(request.toDate());
        LocalDate[] period = switch (request.duration()) {
            case 0 -> new LocalDate[]{today, today};
            case 1 -> new LocalDate[]{today.minusDays(7), today};
            case 2 -> new LocalDate[]{today.withDayOfYear(1), today.withDayOfYear(31)}; // legacy's month was never set
            default -> null;
        };
        if (period != null) {
            // legacy applied the period and the dates both
            from = from == null || from.isBefore(period[0]) ? period[0] : from;
            to = to == null || to.isAfter(period[1]) ? period[1] : to;
        }
        return new Filter(owners.branchIds(), owners.agencyIds(), from, to);
    }

    private QuotationReportRow row(QuoteRaw raw) {
        return new QuotationReportRow(raw.quotationId(), raw.clientName(), raw.company(), raw.mobileNo(), raw.email(),
                text(raw.created()), text(raw.travel()), raw.agencyName(), raw.status(), 0, tripType(raw));
    }

    /** "" when the quote is not a flight or its widget cannot be read, as legacy. */
    private static String tripType(QuoteRaw raw) {
        if (!FLIGHT_TYPES.contains(raw.type()) || raw.flightWidget() == null) {
            return "";
        }
        try {
            if (LegacySerialReader.read(raw.flightWidget()) instanceof Obj widget) {
                Object tripType = widget.get("tripType");
                return tripType == null ? null : tripType.toString();
            }
        } catch (LegacySerialReader.UnreadableException e) {
            log.warn("[QuotationReportService][tripType] quote={} FLIGHT_WIDGET not readable: {}", raw.quotationId(),
                    e.getMessage());
        }
        return "";
    }

    /** Null when empty; 400 when it is not MM/dd/yyyy. */
    public static LocalDate day(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(value.trim(), US_DAY);
        } catch (DateTimeParseException e) {
            throw new BadRequestException(BAD_DAY);
        }
    }

    /** As legacy {@code Timestamp.toString()}; "" when there is none. */
    public static String text(Timestamp time) {
        return time == null ? "" : time.toString();
    }

    private static String isoDay(Timestamp time) {
        return time == null ? "" : time.toLocalDateTime().toLocalDate().toString();
    }
}
