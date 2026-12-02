package com.odeysys.portal.quote;

import com.odeysys.common.jdbc.JdbcTimes;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.portal.auth.session.AgentRoles;
import com.odeysys.portal.auth.session.PortalSessionUser;
import com.odeysys.portal.report.excel.LegacyXls;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Saved quotes: the spreadsheet download and rejecting a quote; same paths as legacy {@code MyQuotesController}.
 * The quotes list itself ({@code POST /v2/booking/myQuotes}) shows the saved flight options, which legacy stored as
 * Java-serialized objects; it is ported with the flight slice. Filters are bound parameters and both endpoints are
 * limited to the caller's agency (legacy let anyone reject any quote).
 */
@RestController
@RequiredArgsConstructor
public class QuoteController {

    static final List<String> REJECT_REMARKS = List.of("", "Changes & new quote issued", "Cost", "No response",
            "Options not suitable", "Trip cancelled", "Other");
    private static final DateTimeFormatter REQUEST_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final JdbcClient jdbc;

    /** Legacy {@code SearchMyQuotesRequestDTO}; dates {@code dd/MM/yyyy}, dateType 0 = creation date, else travel date. */
    public record QuoteSearch(String quotesNo, String name, String companyName, String email, Integer dateType,
                              String fromDate, String toDate, List<String> quoteStatusValue) {
    }

    public record RejectRequest(@NotNull Integer remarks, @NotNull Integer status) {
    }

    @PostMapping("/v2/booking/downloadMyQuotes")
    public void download(@AuthenticationPrincipal PortalSessionUser user, @RequestBody QuoteSearch search,
                         HttpServletResponse response) {
        StringBuilder sql = new StringBuilder("""
                SELECT QUOTATION_ID, CLIENT_NAME, CLIENT_EMAIL_ID, CREATION_TIME, AGENCY_NAME, STATUS, TRAVEL_DATE
                FROM TT_TS_QUOTATION WHERE AGENCY_ID = ?""");
        List<Object> params = new ArrayList<>(List.of(user.getAgentId()));
        List<String> statuses = search.quoteStatusValue() == null ? List.of() : search.quoteStatusValue();
        if (!statuses.isEmpty() && !statuses.contains("-1")) {
            sql.append(" AND STATUS IN (").append(String.join(",", statuses.stream().map(s -> "?").toList())).append(")");
            params.addAll(statuses);
        }
        prefix(sql, params, search.quotesNo(), "QUOTATION_ID");
        prefix(sql, params, search.name(), "CLIENT_NAME");
        prefix(sql, params, search.companyName(), "CLIENT_COMPANY");
        if (notBlank(search.email())) {
            sql.append(" AND CLIENT_EMAIL_ID LIKE ?");
            params.add("%" + escapeLike(search.email().trim()) + "%");
        }
        if (notBlank(search.fromDate()) && notBlank(search.toDate())) {
            String column = search.dateType() == null || search.dateType() == 0 ? "CREATION_TIME" : "TRAVEL_DATE";
            sql.append(" AND DATE(").append(column).append(") BETWEEN ? AND ?");
            params.add(parse(search.fromDate()));
            params.add(parse(search.toDate()));
        }
        if (AgentRoles.isPlainAgent(user)) {
            sql.append(" AND CREATED_BY = ?");
            params.add(user.getUserId());
        }
        sql.append(" ORDER BY CREATION_TIME DESC");

        LegacyXls xls = new LegacyXls("Quote Report", 18).title(" Quote Report ", 11, 3)
                .header(List.of("Sn No.", "Quote No.", "Client/ Passenger Name", "Email Id", "Product Type",
                        "Date Created", "Agent Name", "Status", "Travel Date"));
        int[] n = {1};
        jdbc.sql(sql.toString()).params(params).query(rs -> {
            xls.row(Arrays.asList(n[0]++, rs.getString(1), rs.getString(2), rs.getString(3), "Flight",
                    isoDay(JdbcTimes.timestamp(rs, 4)), rs.getString(5), statusName(rs.getInt(6)), isoDay(JdbcTimes.timestamp(rs, 7))));
        });
        xls.writeTo(response, "Quote_Report.xls");
    }

    /** Legacy answers a bare boolean; false when the quote is not the agency's. */
    @PatchMapping("/v2/booking/rejectMyQuotesStatus/{quotesNo}")
    public boolean reject(@AuthenticationPrincipal PortalSessionUser user, @PathVariable String quotesNo,
                          @RequestBody @Valid RejectRequest request) {
        if (request.remarks() < 0 || request.remarks() >= REJECT_REMARKS.size()) {
            throw new BadRequestException("Invalid remarks");
        }
        int updated = jdbc.sql("""
                        UPDATE TT_TS_QUOTATION SET STATUS = ?, REMARK = ?, LAST_MOD_TIME = ?
                        WHERE QUOTATION_ID = ? AND AGENCY_ID = ?""")
                .params(request.status(), REJECT_REMARKS.get(request.remarks()), Timestamp.valueOf(LocalDateTime.now()),
                        quotesNo, user.getAgentId())
                .update();
        return updated > 0;
    }

    private static String statusName(int status) {
        return switch (status) {
            case 0 -> "Open";
            case 1 -> "Booked";
            case 2 -> "Rejected";
            case 3 -> "Expired";
            default -> "";
        };
    }

    private static void prefix(StringBuilder sql, List<Object> params, String value, String column) {
        if (notBlank(value)) {
            sql.append(" AND ").append(column).append(" LIKE ?");
            params.add(escapeLike(value.trim()) + "%");
        }
    }

    private static LocalDate parse(String value) {
        try {
            return LocalDate.parse(value.trim(), REQUEST_DATE);
        } catch (DateTimeParseException e) {
            throw new BadRequestException("Invalid date format. Expected dd/MM/yyyy.");
        }
    }

    private static String isoDay(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime().toLocalDate().toString();
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
