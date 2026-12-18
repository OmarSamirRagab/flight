package com.odeysys.admin.report.repository;

import com.odeysys.admin.common.repository.Page;
import com.odeysys.admin.report.dto.QuotationReportRequest;
import com.odeysys.common.jdbc.JdbcTimes;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * SQL of the admin quotation report and of My Quotes (legacy {@code MidOfficeQuotationDaoImpl}): the quotes of one
 * branch, every value bound.
 */
@Repository
@RequiredArgsConstructor
public class QuotationReportRepository {

    private final JdbcClient jdbc;

    public record QuoteRaw(String quotationId, String clientName, String company, String mobileNo, String email,
                           Timestamp created, Timestamp travel, String agencyName, Integer status, int type,
                           byte[] flightWidget, String remark, Double price, String currency, String savedFrom,
                           long createdBy, int branchId, int agencyId) {
    }

    /**
     * Which quotes: of the branches, for the agencies (null for every quote of the branches, their own included), between
     * the two days of creation or travel (both optional).
     */
    public record Filter(List<Integer> branchIds, List<Integer> agencyIds, LocalDate from, LocalDate to) {
    }

    public long count(QuotationReportRequest request, Filter filter) {
        List<Object> params = new ArrayList<>();
        String where = where(request, filter, params);
        Long total = jdbc.sql("SELECT COUNT(*) FROM TT_TS_QUOTATION qm" + where).params(params).query(Long.class).single();
        return total == null ? 0 : total;
    }

    /** Newest first, as legacy. */
    public List<QuoteRaw> find(QuotationReportRequest request, Filter filter, Page page) {
        List<Object> params = new ArrayList<>();
        String sql = """
                SELECT qm.QUOTATION_ID, qm.CLIENT_NAME, qm.CLIENT_COMPANY,
                       (SELECT c.MOBILE_NO FROM TT_TS_QUOTATION_CLIENT c WHERE c.QUOTATION_ID = qm.QUOTATION_ID LIMIT 1),
                       qm.CLIENT_EMAIL_ID, qm.CREATION_TIME, qm.TRAVEL_DATE, qm.AGENCY_NAME, qm.STATUS, qm.QUOTATION_TYPE,
                       qm.FLIGHT_WIDGET, qm.REMARK, qm.QUOTATION_TOTAL_PRICE, qm.QUOTATION_CURRENCY, qm.QUOTE_SAVE_FROM,
                       qm.CREATED_BY, qm.BRANCH_ID, qm.AGENCY_ID
                FROM TT_TS_QUOTATION qm""" + where(request, filter, params)
                + " ORDER BY qm.CREATION_TIME DESC, qm.QUOTATION_ID";
        return jdbc.sql(page.limit(sql, params)).params(params)
                .query((rs, i) -> new QuoteRaw(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), JdbcTimes.timestamp(rs, 6), JdbcTimes.timestamp(rs, 7), rs.getString(8),
                        rs.getObject(9) == null ? null : rs.getInt(9), rs.getInt(10), rs.getBytes(11), rs.getString(12),
                        rs.getObject(13) == null ? null : rs.getDouble(13), rs.getString(14), rs.getString(15), rs.getLong(16),
                        rs.getInt(17), rs.getInt(18)))
                .list();
    }

    private static String where(QuotationReportRequest request, Filter filter, List<Object> params) {
        StringBuilder sql = new StringBuilder(" WHERE 1 = 1");
        in(sql, params, "qm.BRANCH_ID", filter.branchIds());
        if (filter.agencyIds() != null) {
            agencies(sql, params, filter.agencyIds());
        }
        like(sql, params, "qm.QUOTATION_ID", request.quotesNo(), false);
        like(sql, params, "qm.CLIENT_NAME", request.name(), false);
        like(sql, params, "qm.CLIENT_COMPANY", request.companyName(), false);
        like(sql, params, "qm.CLIENT_EMAIL_ID", request.email(), true);
        String day = request.dateType() == 0 ? "DATE(qm.CREATION_TIME)" : "DATE(qm.TRAVEL_DATE)";
        if (filter.from() != null) {
            sql.append(" AND ").append(day).append(" >= ?");
            params.add(filter.from());
        }
        if (filter.to() != null) {
            sql.append(" AND ").append(day).append(" <= ?");
            params.add(filter.to());
        }
        List<String> statuses = request.quoteStatusValue() == null ? List.of() : request.quoteStatusValue();
        if (!statuses.isEmpty() && !statuses.contains("-1")) {
            sql.append(" AND qm.STATUS IN (").append(String.join(", ", statuses.stream().map(s -> "?").toList())).append(')');
            statuses.forEach(status -> params.add(status.trim()));
        }
        return sql.toString();
    }

    private static void agencies(StringBuilder sql, List<Object> params, List<Integer> agencyIds) {
        List<Integer> agencies = agencyIds.stream().filter(id -> id != ReportOwners.ALL_AGENCIES).toList();
        if (agencyIds.contains(ReportOwners.ALL_AGENCIES)) {
            sql.append(" AND qm.AGENCY_ID IS NOT NULL");
        } else if (agencies.isEmpty()) {
            sql.append(" AND qm.AGENCY_ID IS NULL");
        } else {
            in(sql, params, "qm.AGENCY_ID", agencies);
        }
    }

    private static void in(StringBuilder sql, List<Object> params, String column, List<Integer> ids) {
        sql.append(" AND ").append(column).append(" IN (")
                .append(String.join(", ", ids.stream().map(id -> "?").toList())).append(')');
        params.addAll(ids);
    }

    /** Legacy matched the start of the value (anywhere in the email); {@code %} and {@code _} are taken literally. */
    private static void like(StringBuilder sql, List<Object> params, String column, String value, boolean anywhere) {
        if (value == null || value.isBlank()) {
            return;
        }
        String escaped = value.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        sql.append(" AND ").append(column).append(" LIKE ?");
        params.add((anywhere ? "%" : "") + escaped + "%");
    }
}
