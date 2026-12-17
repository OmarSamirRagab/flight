package com.odeysys.admin.report.repository;

import com.odeysys.admin.report.dto.SalesRequest;
import com.odeysys.common.jdbc.JdbcTimes;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

/**
 * SQL of the admin sales report (legacy {@code MyBookingDaoImpl.getReportSaleReportsSearchResultSql}, product type 0):
 * paid flight bookings, one line per transaction, newest first. Every filter is a bound parameter.
 */
@Repository
@RequiredArgsConstructor
public class SalesRepository {

    private final JdbcClient jdbc;

    /** {@code payable} is the raw FLOAT fare; markup and sales are sums MySQL makes in DOUBLE. */
    public record SalesRaw(String customerName, Timestamp paid, String transactionId, String supplierName,
                           String agentName, float payable, double markup, double sales, String invoiceNumber,
                           String currency, String branchId, String branchName, String agencyName) {
    }

    public List<SalesRaw> find(SalesRequest request, ReportOwners owners) {
        StringBuilder filters = new StringBuilder(" AND AP.CREATION_TIME >= ? AND AP.CREATION_TIME <= ?");
        List<Object> filterParams = new ArrayList<>(List.of(request.invoiceFromDate() + " 00:00:00",
                request.invoiceToDate() + " 23:59:59"));
        add(filters, filterParams, request.invoiceNumber(), " AND FI.INVOICE_NUMBER = ?");
        if (notBlank(request.customerName())) {
            filters.append(" AND CONCAT(AC.FIRST_NAME, ' ', AC.LAST_NAME) LIKE ?");
            filterParams.add(request.customerName().trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
        }
        filters.append(" AND AP.ORDER_TYPE = 0");
        if (!owners.append(filters, filterParams, "AO.AGENCY_ID", "AO.BRANCH_ID",
                " AND (AO.AGENCY_ID IS NULL OR AO.AGENCY_ID = 'null')")) {
            return List.of();
        }
        add(filters, filterParams, request.transactionId(), " AND T.TRANSACTION_ID = ?");
        add(filters, filterParams, request.paymentDate(), " AND DATE(T.CREATION_TIME) = ?");

        String select = """
                SELECT CONCAT(AC.FIRST_NAME, ' ', AC.LAST_NAME) AS NAME, T.CREATION_TIME, T.TRANSACTION_ID, T.ORDER_ID,
                       T.ID, %s AS SUPPLIER_NAME, AO.ORDER_TYPE, AO.ORDER_CURRENCY AS currency, AO.BRANCH_ID AS branchId,
                       BG.GROUP_NAME AS branchName, AG.GROUP_NAME AS agencyName, U.FIRST_NAME,
                       FI.ODEYSYS_FARE AS ptp, FI.INVOICE_NUMBER,
                       CASE WHEN FI.TT_BRANCH_ONFLY_MARKDOWN = 1
                            THEN FI.ODEYSYS_AGENCY_MARKUP + FI.ODEYSYS_AGENT_ONFLY_MARKUP + FI.BRANCH_ONFLY_MARKUP
                            ELSE FI.ODEYSYS_AGENCY_MARKUP + FI.ODEYSYS_AGENT_ONFLY_MARKUP END AS tolrev,
                       CASE WHEN FI.TT_BRANCH_ONFLY_MARKDOWN = 1
                            THEN FI.ODEYSYS_AGENCY_MARKUP + FI.ODEYSYS_AGENT_ONFLY_MARKUP + FI.ODEYSYS_FARE + FI.BRANCH_ONFLY_MARKUP
                            ELSE FI.ODEYSYS_AGENCY_MARKUP + FI.ODEYSYS_AGENT_ONFLY_MARKUP + FI.ODEYSYS_FARE END AS ttot
                FROM TT_TS_AGENT_ORDER_PRODUCT_REF AP
                INNER JOIN TT_TS_AGENT_ORDER AO ON AO.ID = AP.ID
                INNER JOIN TT_TS_AGENT_ORDER_CUSTOMER AC ON AC.ID = AO.ID
                INNER JOIN TT_TS_FB_INVOICE_DETAIL FI ON FI.FB_BOOKING_REF_NO = AP.BOOKING_REF_NO
                INNER JOIN TT_TS_FLIGHT_BOOK FB ON FB.FB_BOOKING_REF_NO = AP.BOOKING_REF_NO
                INNER JOIN TT_TS_TRANSACTION T ON T.ORDER_ID = FB.ORDER_ID AND T.ORDER_ID = AO.ORDER_ID
                INNER JOIN TT_USER U ON FB.CREATED_BY = U.USER_ID
                %s
                LEFT JOIN TT_ORGANIZATION BO ON BO.ORGANIZATION_ID = AO.BRANCH_ID
                LEFT JOIN TT_USER_GROUP BG ON BG.GROUP_ID = BO.GROUP_ID
                LEFT JOIN TT_ORGANIZATION AGO ON AGO.ORGANIZATION_ID = AO.AGENCY_ID
                LEFT JOIN TT_USER_GROUP AG ON AG.GROUP_ID = AGO.GROUP_ID
                WHERE FB.BOOKING_TYPE %s AND FB.BOOKING_STATUS IN (2, 5, 6, 7, 9, 11, 19, 20, 21, 22)""";
        String ownSupplier = select.formatted("FB.SUPPLIER_NAME",
                "INNER JOIN TT_TS_SUPPLIER S ON S.SUPPLIER_NAME = FB.SUPPLIER_NAME", "= 2");
        String searchedSupplier = select.formatted("S.SUPPLIER_NAME",
                "INNER JOIN TT_TS_SUPPLIER_CREDENTIAL SC ON SC.CREDENTIAL_ID = FI.SEARCH_PCC_ID"
                        + " INNER JOIN TT_TS_SUPPLIER S ON S.SUPPLIER_ID = SC.SUPPLIER_ID", "<> 2");
        String sql = """
                SELECT ANY_VALUE(X.NAME), X.CREATION_TIME, X.TRANSACTION_ID, X.SUPPLIER_NAME, ANY_VALUE(X.FIRST_NAME),
                       ANY_VALUE(X.ptp), ANY_VALUE(X.tolrev), ANY_VALUE(X.ttot), ANY_VALUE(X.INVOICE_NUMBER),
                       ANY_VALUE(X.currency), ANY_VALUE(X.branchId), ANY_VALUE(X.branchName), ANY_VALUE(X.agencyName)
                FROM (""" + ownSupplier + filters + " UNION " + searchedSupplier + filters + ") X"
                + " GROUP BY X.ID, X.NAME, X.CREATION_TIME, X.TRANSACTION_ID, X.SUPPLIER_NAME, X.ORDER_TYPE, X.FIRST_NAME,"
                + " X.ORDER_ID ORDER BY X.CREATION_TIME DESC, X.TRANSACTION_ID";
        List<Object> params = new ArrayList<>(filterParams);
        params.addAll(filterParams);
        return jdbc.sql(sql).params(params)
                .query((rs, i) -> new SalesRaw(rs.getString(1), JdbcTimes.timestamp(rs, 2), rs.getString(3),
                        rs.getString(4), rs.getString(5), rs.getFloat(6), rs.getDouble(7), rs.getDouble(8),
                        rs.getString(9), rs.getString(10), rs.getString(11), rs.getString(12), rs.getString(13)))
                .list();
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
}
