package com.odeysys.portal.quote.repository;

import com.odeysys.common.jdbc.JdbcTimes;
import com.odeysys.portal.quote.dto.QuoteSearch;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** SQL of the saved quotes ({@code TT_TS_QUOTATION}). */
@Repository
@RequiredArgsConstructor
public class QuoteRepository {

    private final JdbcClient jdbc;

    public record QuoteRow(String quotationId, String clientName, String clientEmail, Timestamp creationTime,
                           String agencyName, int status, Timestamp travelDate) {
    }

    /**
     * Streams the agency's quotes matching the search, newest first, to {@code handler} row by row. {@code from} /
     * {@code to} filter only when both are given; {@code createdBy} limits to one agent's quotes when not null.
     */
    public void forEachQuote(String agencyId, QuoteSearch search, LocalDate from, LocalDate to, Integer createdBy,
                             Consumer<QuoteRow> handler) {
        StringBuilder sql = new StringBuilder("""
                SELECT QUOTATION_ID, CLIENT_NAME, CLIENT_EMAIL_ID, CREATION_TIME, AGENCY_NAME, STATUS, TRAVEL_DATE
                FROM TT_TS_QUOTATION WHERE AGENCY_ID = ?""");
        List<Object> params = new ArrayList<>(List.of(agencyId));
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
        if (from != null && to != null) {
            String column = search.dateType() == null || search.dateType() == 0 ? "CREATION_TIME" : "TRAVEL_DATE";
            sql.append(" AND DATE(").append(column).append(") BETWEEN ? AND ?");
            params.add(from);
            params.add(to);
        }
        if (createdBy != null) {
            sql.append(" AND CREATED_BY = ?");
            params.add(createdBy);
        }
        sql.append(" ORDER BY CREATION_TIME DESC");

        jdbc.sql(sql.toString()).params(params).query(rs -> {
            handler.accept(new QuoteRow(rs.getString(1), rs.getString(2), rs.getString(3), JdbcTimes.timestamp(rs, 4),
                    rs.getString(5), rs.getInt(6), JdbcTimes.timestamp(rs, 7)));
        });
    }

    /** Sets the status and remark of the agency's quote; returns the number of rows updated. */
    public int updateStatus(Integer status, String remark, Timestamp now, String quotesNo, String agencyId) {
        return jdbc.sql("""
                        UPDATE TT_TS_QUOTATION SET STATUS = ?, REMARK = ?, LAST_MOD_TIME = ?
                        WHERE QUOTATION_ID = ? AND AGENCY_ID = ?""")
                .params(status, remark, now, quotesNo, agencyId)
                .update();
    }

    private static void prefix(StringBuilder sql, List<Object> params, String value, String column) {
        if (notBlank(value)) {
            sql.append(" AND ").append(column).append(" LIKE ?");
            params.add(escapeLike(value.trim()) + "%");
        }
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
