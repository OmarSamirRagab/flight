package com.odeysys.portal.quote.repository;

import com.odeysys.portal.quote.dto.QuoteSearch;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** SQL of the saved quotes list ({@code TT_TS_QUOTATION} with its client and product rows). Read only. */
@Repository
@RequiredArgsConstructor
public class MyQuotesRepository {

    private final JdbcClient jdbc;

    public record QuoteRow(String quotationId, String remark, String clientName, String clientCompany,
                           String clientEmail, LocalDateTime creationTime, LocalDate travelDate, String agencyName,
                           Integer status, Double totalPrice, String currency, String saveFrom, long createdBy,
                           int quotationType, byte[] flightWidget, String mobileNo) {
    }

    /** The two option blobs of one product row (one of them is set). */
    public record ProductBlobs(byte[] flightOption, byte[] roundTripOption) {
    }

    private record Filter(String where, List<Object> params) {
    }

    /** Legacy {@code QuotationDaoImpl.searchQuotationList} for the my-quotes page, with bound parameters. */
    private static Filter filter(String agencyId, QuoteSearch search, LocalDate from, LocalDate to,
                                 Integer createdBy) {
        StringBuilder where = new StringBuilder(" WHERE q.AGENCY_ID = ?");
        List<Object> params = new ArrayList<>(List.of(agencyId));
        List<String> statuses = search.quoteStatusValue() == null ? List.of() : search.quoteStatusValue();
        if (!statuses.isEmpty() && !statuses.contains("-1")) {
            where.append(" AND q.STATUS IN (").append(String.join(",", statuses.stream().map(s -> "?").toList()))
                    .append(")");
            params.addAll(statuses);
        }
        prefix(where, params, search.quotesNo(), "q.QUOTATION_ID");
        prefix(where, params, search.name(), "q.CLIENT_NAME");
        prefix(where, params, search.companyName(), "q.CLIENT_COMPANY");
        if (notBlank(search.email())) {
            where.append(" AND q.CLIENT_EMAIL_ID LIKE ?");
            params.add("%" + escapeLike(search.email().trim()) + "%");
        }
        if (from != null && to != null) {
            String column = search.dateType() == null || search.dateType() == 0 ? "q.CREATION_TIME" : "q.TRAVEL_DATE";
            where.append(" AND DATE(").append(column).append(") BETWEEN ? AND ?");
            params.add(from);
            params.add(to);
        }
        if (createdBy != null) {
            where.append(" AND q.CREATED_BY = ?");
            params.add(createdBy);
        }
        return new Filter(where.toString(), params);
    }

    public long count(String agencyId, QuoteSearch search, LocalDate from, LocalDate to, Integer createdBy) {
        Filter filter = filter(agencyId, search, from, to, createdBy);
        return jdbc.sql("SELECT COUNT(*) FROM TT_TS_QUOTATION q" + filter.where()).params(filter.params())
                .query(Long.class).single();
    }

    /** Newest first; one page when {@code size} is positive, else all. */
    public List<QuoteRow> find(String agencyId, QuoteSearch search, LocalDate from, LocalDate to, Integer createdBy,
                               int page, int size) {
        Filter filter = filter(agencyId, search, from, to, createdBy);
        String sql = """
                SELECT q.QUOTATION_ID, q.REMARK, q.CLIENT_NAME, q.CLIENT_COMPANY, q.CLIENT_EMAIL_ID, q.CREATION_TIME,
                       q.TRAVEL_DATE, q.AGENCY_NAME, q.STATUS, q.QUOTATION_TOTAL_PRICE, q.QUOTATION_CURRENCY,
                       q.QUOTE_SAVE_FROM, q.CREATED_BY, q.QUOTATION_TYPE, q.FLIGHT_WIDGET,
                       (SELECT c.MOBILE_NO FROM TT_TS_QUOTATION_CLIENT c WHERE c.QUOTATION_ID = q.QUOTATION_ID LIMIT 1)
                FROM TT_TS_QUOTATION q""" + filter.where() + " ORDER BY q.CREATION_TIME DESC";
        List<Object> params = new ArrayList<>(filter.params());
        if (size > 0) {
            sql += " LIMIT ?, ?";
            params.add((Math.max(page, 1) - 1) * size);
            params.add(size);
        }
        return jdbc.sql(sql).params(params)
                .query((rs, i) -> {
                    double price = rs.getDouble(10);
                    Double totalPrice = rs.wasNull() ? null : price;
                    return new QuoteRow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                            rs.getString(5), rs.getObject(6, LocalDateTime.class), rs.getObject(7, LocalDate.class),
                            rs.getString(8), rs.getObject(9, Integer.class), totalPrice, rs.getString(11),
                            rs.getString(12), rs.getLong(13), rs.getInt(14), rs.getBytes(15), rs.getString(16));
                })
                .list();
    }

    /** Product blobs by quotation id, in product order. */
    public Map<String, List<ProductBlobs>> findProducts(Collection<String> quotationIds) {
        Map<String, List<ProductBlobs>> result = new LinkedHashMap<>();
        if (quotationIds.isEmpty()) {
            return result;
        }
        String marks = String.join(",", quotationIds.stream().map(id -> "?").toList());
        jdbc.sql("SELECT QUOTATION_ID, FLIGHTOPTION, ROUNDTRIP_FLIGHTOPTION FROM TT_TS_QUOTATION_PRODUCTS"
                        + " WHERE QUOTATION_ID IN (" + marks + ") ORDER BY QUOTATION_ID, PRODUCT_SEQ")
                .params(new ArrayList<>(quotationIds))
                .query(rs -> {
                    result.computeIfAbsent(rs.getString(1), k -> new ArrayList<>())
                            .add(new ProductBlobs(rs.getBytes(2), rs.getBytes(3)));
                });
        return result;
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
