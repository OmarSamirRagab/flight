package com.odeysys.admin.report.service;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.report.dto.FinanceReportRequest;
import com.odeysys.admin.report.dto.FinanceReportRow;
import com.odeysys.admin.report.repository.FinanceReportRepository;
import com.odeysys.admin.report.repository.FinanceReportRepository.Call;
import com.odeysys.admin.report.repository.FinanceReportRepository.Result;
import com.odeysys.admin.report.repository.ReportOwners;
import com.odeysys.common.web.PaginatedResponse;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * The finance report and its zipped CSV (legacy {@code ReportsApplicationServiceImpl.financeReport},
 * {@code ReportDashboardController.financeReportResult}, {@code ReportService.prepareFinanceReport} and
 * {@code downloadFinanceReportExcel}), scoped like the other reports. The rows and every amount come from legacy's
 * procedure; this class only turns them into legacy's JSON and CSV.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FinanceReportService {

    static final List<String> HEADERS = List.of("Title", "Passenger Type", "Client Name", "Customer Type", "Nationality",
            "DOB", "Ticket Number", "Airline Code", "Airline Name", "Airline PNR", "GDS PNR", "Trip Type", "Booking Date",
            "Travel Date", "Origin", "Final Destination", "Segment 1", "Segment 2", "Segment 3", "Segment 4", "Segment 5",
            "Segments", "Total Number Of Segments", "Trip Type", "Booking Class", "Cabin", "Status", "Supplier",
            "Net Basic Fare", "Gross Basic Fare", "Total_Payable_To_Supplier", "Net Tax", "SSR Amount", "Total(EGP)", "Profit",
            "Discount", "Refund Amount", "Refund Commission", "Reissue Amount", "Reissue Commission", "Airline Commission",
            "Type of Payment", "Date of Payment", "Invoice No.", "Supplier Payment Method", "Net Revenue",
            "Branch on the fly markup", "Branch", "Agency", "Agency Code", "Employee User Name", "Booking Type", "IATA Name",
            "Refund Date", "NDC Staff Name", "Total Surcharge Amount", "Bank Charge %", "State Name", "City Name",
            "Refund Mode");
    /** Procedure columns written before the category columns, in CSV order (60 = passenger type after the title). */
    private static final int[] BEFORE_CATEGORIES = {0, 60, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19,
            20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32, 33, 34, 35, 36, 37, 38, 39, 40, 41, 42, 62, 43, 44, 45, 46, 47};
    /** Procedure columns legacy read as numbers (Double.toString in the CSV). */
    private static final List<Integer> NUMBERS = List.of(27, 28, 29, 30, 31, 33, 34, 35, 36, 37, 38, 39, 43, 44, 53);
    private static final int AGENCY_CODE_HEADER = HEADERS.indexOf("Agency Code");

    private final FinanceReportRepository repository;
    private final ReportScopeService scopes;
    private final JsonMapper jsonMapper;

    /** Pages count from 1 (a missing or lower page is the first); a missing size is 10. */
    public PaginatedResponse<FinanceReportRow> search(AdminSessionUser user, FinanceReportRequest request, Integer page,
                                                      Integer size) {
        int number = page == null || page < 1 ? 1 : page;
        int length = size == null || size < 1 ? 10 : size;
        // legacy's offset was (page - 1) * 10 whatever the size
        Result result = run(user, request, length, (number - 1) * length, "WebDisplay");
        if (result == null) {
            return new PaginatedResponse<>(List.of(), 0);
        }
        return new PaginatedResponse<>(result.rows().stream().map(FinanceReportService::row).toList(), result.total());
    }

    /** A zip holding Finance_Report.csv with every row (legacy sent an empty body, not a zip, when there was none). */
    public void download(AdminSessionUser user, FinanceReportRequest request, HttpServletResponse response) {
        Result result = run(user, request, null, null, "Excel");
        response.setContentType("application/zip");
        response.setHeader("Content-Disposition", "attachment; filename=Finance_Report.zip");
        try (OutputStream out = response.getOutputStream()) {
            writeZip(result == null ? new Result(List.of(), 0, List.of()) : result, out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    void writeZip(Result result, OutputStream out) throws IOException {
        ZipOutputStream zip = new ZipOutputStream(out);
        zip.putNextEntry(new ZipEntry("Finance_Report.csv"));
        Writer csv = new OutputStreamWriter(zip, StandardCharsets.UTF_8);
        List<String> headers = new ArrayList<>(HEADERS);
        headers.addAll(AGENCY_CODE_HEADER + 1, result.categories());
        line(csv, headers);
        for (Object[] row : result.rows()) {
            line(csv, csvRow(row, result.categories()));
        }
        csv.flush();
        zip.closeEntry();
        zip.finish();
    }

    private List<String> csvRow(Object[] row, List<String> categories) {
        List<String> values = new ArrayList<>();
        for (int column : BEFORE_CATEGORIES) {
            values.add(NUMBERS.contains(column) ? number(row[column]) : column == 21 ? String.valueOf(integer(row[21]))
                    : text(row[column]));
        }
        Map<String, String> assigned = categories(row.length > 61 ? row[61] : null);
        categories.forEach(category -> values.add(assigned.getOrDefault(category, "")));
        String refundDate = text(row[51]);
        values.addAll(List.of(text(row[48]), text(row[49]), text(row[50]), "null".equalsIgnoreCase(refundDate) ? "" : refundDate,
                text(row[52]), number(row[53]), row.length > 64 && row[64] != null ? number(row[64]) : "", text(row[54]),
                text(row[55]), text(row[63])));
        return values;
    }

    /** Each category of the row's agency with its attribute names joined by "- ", the first when a name repeats. */
    private Map<String, String> categories(Object json) {
        Map<String, String> assigned = new LinkedHashMap<>();
        if (json == null || json.toString().isBlank()) {
            return assigned;
        }
        try {
            JsonNode list = jsonMapper.readTree(json.toString());
            for (JsonNode category : list) {
                List<String> names = new ArrayList<>();
                for (JsonNode attribute : category.path("ASSIGNED_ATTRIBUTES")) {
                    JsonNode name = attribute.get("ATTRIBUTE_NAME");
                    names.add(name == null || name.isNull() ? "null" : name.asString());
                }
                JsonNode name = category.get("CATEGORY_NAME");
                assigned.putIfAbsent(name == null || name.isNull() ? null : name.asString(), String.join("- ", names));
            }
        } catch (JacksonException e) {
            // legacy failed with 500
            log.warn("[FinanceReportService][categories] assigned categories not readable: {}", e.getMessage());
        }
        return assigned;
    }

    /** Null when no organization code is found, so there is nothing to report (legacy failed or reported everything). */
    private Result run(AdminSessionUser user, FinanceReportRequest request, Integer limit, Integer offset, String action) {
        List<Integer> agencies = request.agencyIds() == null ? List.of() : request.agencyIds();
        ReportOwners owners = scopes.resolve(user, request.branchIds(), agencies);
        List<Integer> branches = owners.branchIds().stream().filter(id -> id != ReportOwners.ALL_AGENCIES).toList();
        List<String> branchCodes = repository.findCodes(branches, 2);
        if (branchCodes.isEmpty()) {
            return null;
        }
        String agencyCodes = null;
        if (owners.agencyIds().contains(ReportOwners.ALL_AGENCIES)) {
            agencyCodes = "ALL";
        } else if (!owners.agencyIds().isEmpty()) {
            List<String> codes = repository.findCodes(owners.agencyIds(), 3);
            if (codes.isEmpty()) {
                return null;
            }
            agencyCodes = String.join(",", codes);
        }
        boolean refund = request.dateType() != null && request.dateType() != 0;
        return repository.run(new Call(refund, request.fromDate() + " 00:00:00", request.toDate() + " 23:59:59",
                String.join(",", branchCodes), agencyCodes, limit, offset, action, user.getUserId()));
    }

    static FinanceReportRow row(Object[] row) {
        return new FinanceReportRow(text(row[45]), text(row[46]), nullable(row[57]), text(row[42]), nullable(row[1]),
                time(row[11]), day(row[12]), integer(row[58]), text(row[48]), text(row[25]), 0, 1, "", text(row[47]),
                text(row[62]), text(row[63]));
    }

    /** Legacy's {@code String.valueOf}: a missing value is "null"; times as {@code Timestamp.toString()}. */
    static String text(Object value) {
        return switch (value) {
            case LocalDateTime time -> Timestamp.valueOf(time).toString();
            case null -> "null";
            default -> String.valueOf(value);
        };
    }

    private static String nullable(Object value) {
        return value == null ? null : text(value);
    }

    private static String time(Object value) {
        return switch (value) {
            case LocalDateTime time -> Timestamp.valueOf(time).toString();
            case Timestamp time -> time.toString();
            case null -> null; // legacy failed with 500
            default -> value.toString();
        };
    }

    private static String day(Object value) {
        return switch (value) {
            case LocalDateTime time -> time.toLocalDate().toString();
            case LocalDate date -> date.toString();
            case null -> null; // legacy failed with 500
            default -> value.toString();
        };
    }

    /** As legacy's Double: "0.0", "1234.5", "1.0E7"; a missing amount is "null". */
    static String number(Object value) {
        return switch (value) {
            case null -> "null";
            case Number n -> Double.toString(n instanceof BigDecimal decimal ? decimal.doubleValue() : n.doubleValue());
            default -> {
                try {
                    yield Double.toString(Double.parseDouble(value.toString().trim()));
                } catch (NumberFormatException e) {
                    yield value.toString();
                }
            }
        };
    }

    private static Integer integer(Object value) {
        return switch (value) {
            case null -> 0;
            case Number n -> n.intValue();
            default -> {
                try {
                    yield Integer.parseInt(value.toString().trim());
                } catch (NumberFormatException e) {
                    yield 0;
                }
            }
        };
    }

    /** One CSV line as opencsv wrote it: every value quoted, quotes doubled, "\n" at the end. */
    private static void line(Writer csv, List<String> values) throws IOException {
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                line.append(',');
            }
            String value = values.get(i);
            if (value != null) {
                line.append('"').append(value.replace("\"", "\"\"")).append('"');
            }
        }
        csv.write(line.append('\n').toString());
    }
}
