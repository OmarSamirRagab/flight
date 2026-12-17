package com.odeysys.admin.report.repository;

import com.odeysys.admin.agency.model.AgencyScope;
import com.odeysys.admin.common.repository.Page;
import com.odeysys.admin.report.dto.TotalDueRequest;
import com.odeysys.common.jdbc.JdbcTimes;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * SQL of the admin total due report (legacy {@code MyBookingDaoImpl.getReportTotalDueToOdeysysSearchResultSql} with
 * product type 0 and customer type 0): retail flight bookings in the due statuses. Every filter is a bound parameter.
 */
@Repository
@RequiredArgsConstructor
public class TotalDueRepository {

    private static final String OWN_BRANCHES = "(SELECT own.GROUP_ID FROM TT_GROUP_USER_MAPPING own WHERE own.USER_ID = ?)";

    private final JdbcClient jdbc;

    /** {@code amount} is the raw FLOAT, as legacy formats it. */
    public record TotalDueRaw(Timestamp invoiced, String customerName, String bookingReference, float amount,
                              String invoiceNumber, String currency, String branchId, String branchName,
                              String agencyName) {
    }

    public long count(TotalDueRequest request, AgencyScope scope) {
        Query query = query(request, scope);
        if (query == null) {
            return 0;
        }
        Long total = jdbc.sql("SELECT COUNT(*) FROM (" + query.sql() + ") counted").params(query.params())
                .query(Long.class).single();
        return total == null ? 0 : total;
    }

    public List<TotalDueRaw> find(TotalDueRequest request, AgencyScope scope, Page page) {
        Query query = query(request, scope);
        if (query == null) {
            return List.of();
        }
        List<Object> params = new ArrayList<>(query.params());
        String sql = page.limit(query.sql() + " ORDER BY createddate DESC, ref", params);
        return jdbc.sql(sql).params(params)
                .query((rs, i) -> new TotalDueRaw(JdbcTimes.timestamp(rs, 1), rs.getString(2), rs.getString(3),
                        rs.getFloat(5), rs.getString(7), rs.getString(8), rs.getString(9), rs.getString(10),
                        rs.getString(11)))
                .list();
    }

    /** Null when the request selects no branch and no agency, so nothing can match. */
    private static Query query(TotalDueRequest request, AgencyScope scope) {
        StringBuilder sql = new StringBuilder("""
                SELECT A.CREATION_TIME AS createddate, CONCAT(C.FIRST_NAME, ' ', C.LAST_NAME) AS custname,
                       A.BOOKING_REF_NO AS ref, COALESCE(D.SP_PNR, '') AS sppnr, B.ODEYSYS_FARE AS amount,
                       E.ORDER_ID AS orderid, B.INVOICE_NUMBER AS invoiceNo, ANY_VALUE(O.ORDER_CURRENCY) AS currency,
                       ANY_VALUE(O.BRANCH_ID) AS branchId, ANY_VALUE(BG.GROUP_NAME) AS branchName,
                       ANY_VALUE(AG.GROUP_NAME) AS agencyName
                FROM TT_TS_AGENT_ORDER_PRODUCT_REF A
                INNER JOIN TT_TS_FB_INVOICE_DETAIL B ON A.BOOKING_REF_NO = B.FB_BOOKING_REF_NO
                INNER JOIN TT_TS_AGENT_ORDER_CUSTOMER C ON A.ID = C.ID
                INNER JOIN TT_TS_FB_SEGMENT_DETAIL D ON A.BOOKING_REF_NO = D.FB_BOOKING_REF_NO
                INNER JOIN TT_TS_AGENT_ORDER O ON O.ID = C.ID
                INNER JOIN TT_TS_FLIGHT_BOOK E ON E.ORDER_ID = O.ORDER_ID AND E.BOOKING_STATUS IN (2, 5, 7, 8, 9, 20, 23)
                LEFT JOIN TT_ORGANIZATION BO ON BO.ORGANIZATION_ID = O.BRANCH_ID
                LEFT JOIN TT_USER_GROUP BG ON BG.GROUP_ID = BO.GROUP_ID
                LEFT JOIN TT_ORGANIZATION AO ON AO.ORGANIZATION_ID = O.AGENCY_ID
                LEFT JOIN TT_USER_GROUP AG ON AG.GROUP_ID = AO.GROUP_ID
                WHERE A.CREATION_TIME BETWEEN ? AND ? AND C.CUSTOMER_TYPE = 0 AND A.ORDER_TYPE = 0""");
        List<Object> params = new ArrayList<>(List.of(request.invoiceFromDate() + " 00:00:00",
                request.invoiceToDate() + " 23:59:59"));
        if (!owners(sql, params, request, scope)) {
            return null;
        }
        add(sql, params, request.invoiceNumber(), " AND B.INVOICE_NUMBER = ?");
        if (notBlank(request.customerName())) {
            sql.append(" AND CONCAT(C.FIRST_NAME, ' ', C.LAST_NAME) LIKE ?");
            params.add(request.customerName().trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
        }
        add(sql, params, request.bookingReference(), " AND A.BOOKING_REF_NO = ?");
        sql.append(" GROUP BY createddate, invoiceNo, custname, ref, sppnr, amount, orderid");
        return new Query(sql.toString(), params);
    }

    /**
     * Whose bookings, as legacy: every agency of the branches ("ALL"), the agencies chosen, or with no agency the
     * branches' own bookings. Branches and agencies outside the user's {@link AgencyScope} never match.
     */
    private static boolean owners(StringBuilder sql, List<Object> params, TotalDueRequest request, AgencyScope scope) {
        List<Integer> branches = request.branches().stream().filter(id -> id != null).toList();
        List<Integer> agencies = request.agencies().stream()
                .filter(id -> id != null && id != TotalDueRequest.ALL_AGENCIES).toList();
        if (request.allAgencies()) {
            if (branches.isEmpty()) {
                return false;
            }
            sql.append("""
                     AND O.AGENCY_ID IN (SELECT org.ORGANIZATION_ID FROM TT_USER_GROUP gm
                        JOIN TT_ORGANIZATION org ON org.GROUP_ID = gm.GROUP_ID
                        WHERE org.ORGANIZATION_TYPE = 3 AND org.APPROVAL_STATUS = 1 AND org.STATUS = 1""");
            in(sql, params, "gm.PARENT_GROUP", branches);
            scope(sql, params, "gm.PARENT_GROUP", scope);
        } else if (!agencies.isEmpty()) {
            sql.append("""
                     AND O.AGENCY_ID IN (SELECT org.ORGANIZATION_ID FROM TT_ORGANIZATION org
                        JOIN TT_USER_GROUP gm ON gm.GROUP_ID = org.GROUP_ID WHERE org.ORGANIZATION_TYPE = 3""");
            in(sql, params, "org.GROUP_ID", agencies);
            scope(sql, params, "gm.PARENT_GROUP", scope);
        } else if (!branches.isEmpty()) {
            sql.append(" AND (O.AGENCY_ID IS NULL OR O.AGENCY_ID = 'null')"
                    + " AND O.BRANCH_ID IN (SELECT org.ORGANIZATION_ID FROM TT_ORGANIZATION org WHERE org.ORGANIZATION_TYPE = 2");
            in(sql, params, "org.GROUP_ID", branches);
            scope(sql, params, "org.GROUP_ID", scope);
        } else {
            return false;
        }
        sql.append(')');
        return true;
    }

    private static void in(StringBuilder sql, List<Object> params, String column, List<Integer> ids) {
        sql.append(" AND ").append(column).append(" IN (").append(String.join(", ", Collections.nCopies(ids.size(), "?")))
                .append(')');
        params.addAll(ids);
    }

    private static void scope(StringBuilder sql, List<Object> params, String column, AgencyScope scope) {
        if (scope.branchesOfUserId() != null) {
            sql.append(" AND ").append(column).append(" IN ").append(OWN_BRANCHES);
            params.add(scope.branchesOfUserId());
        }
    }

    private static void add(StringBuilder sql, List<Object> params, String value, String clause) {
        if (notBlank(value)) {
            sql.append(clause);
            params.add(value.trim());
        }
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    private record Query(String sql, List<Object> params) {
    }
}
