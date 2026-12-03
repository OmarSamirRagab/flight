package com.odeysys.portal.report.repository;

import com.odeysys.common.jdbc.JdbcTimes;
import com.odeysys.portal.report.dto.BookingReportRequest;
import com.odeysys.portal.report.dto.SalesReportRequest;
import com.odeysys.portal.report.dto.StatementReportRequest;
import com.odeysys.portal.report.dto.TotalDueRequest;
import com.odeysys.portal.report.model.Paging;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

/**
 * SQL of the agent's reports (legacy {@code BookingReportApplicationService}, {@code SalesReportsApplicationService},
 * {@code StatementReportApplicationService}, {@code ReportsApplicationServiceCommonImpl}: same tables and filters).
 * Every filter is a bound parameter. Rows come back raw; the service formats them.
 */
@Repository
@RequiredArgsConstructor
public class ReportRepository {

    private final JdbcClient jdbc;

    public record BookingReportRaw(String bookingRefNo, String clientName, Timestamp created, String customerType,
                                   Timestamp tripStart, int noOfPax, String agentName, String status, String orderId,
                                   String invoiceNo) {
    }

    public record SalesRaw(String customerName, Timestamp paid, String transactionId, String supplierName,
                           String agentName, double payable, double markup, double sales, String invoiceNumber,
                           String currency) {
    }

    /** {@code walletBalance} is null when the column is NULL. */
    public record StatementRaw(String agencyName, String branchName, String orgId, Timestamp issued,
                               String productName, String transactionId, float amount, int type, Float walletBalance,
                               String status, String pnr, String ticketNumber, String route, String paxName,
                               String totalPayable, String discount, String airlineCode, String initiatedBy) {
    }

    public record TotalDueRaw(Timestamp invoiced, String customerName, String bookingReference, float amount,
                              String invoiceNumber, String currency, String branchId) {
    }

    // ================================================================ booking report

    public Long countBookings(String agencyCode, int reportUser, BookingReportRequest request) {
        Query query = bookingQuery(agencyCode, reportUser, request);
        return jdbc.sql("SELECT COUNT(DISTINCT FB.FB_BOOKING_REF_NO)" + query.from()).params(query.params())
                .query(Long.class).single();
    }

    public List<BookingReportRaw> findBookings(String agencyCode, int reportUser, BookingReportRequest request,
                                               Paging paging) {
        Query query = bookingQuery(agencyCode, reportUser, request);
        String sql = """
                SELECT FB.FB_BOOKING_REF_NO, ANY_VALUE(CONCAT(AC.FIRST_NAME, ' ', AC.LAST_NAME)), FB.CREATION_TIME,
                       ANY_VALUE(AC.CUSTOMER_TYPE),
                       (SELECT SUBFS.TRAVEL_DATE FROM TT_TS_FB_SEGMENT_DETAIL SUBFS
                        WHERE SUBFS.FB_BOOKING_REF_NO = FB.FB_BOOKING_REF_NO AND SUBFS.SEGMENT_NO = 1 LIMIT 1),
                       FB.NO_OF_PASSENGER, ANY_VALUE(U.FIRST_NAME), ANY_VALUE(EV.VALUE), FB.ORDER_ID,
                       ANY_VALUE(FI.INVOICE_NUMBER)""" + query.from()
                + " GROUP BY FB.FB_BOOKING_REF_NO, FB.CREATION_TIME, FB.NO_OF_PASSENGER, FB.ORDER_ID"
                + " ORDER BY FB.CREATION_TIME DESC";
        List<Object> params = new ArrayList<>(query.params());
        sql = limit(sql, params, paging);
        return jdbc.sql(sql).params(params)
                .query((rs, i) -> new BookingReportRaw(rs.getString(1), rs.getString(2), JdbcTimes.timestamp(rs, 3),
                        rs.getString(4), JdbcTimes.timestamp(rs, 5), rs.getInt(6), rs.getString(7), rs.getString(8),
                        rs.getString(9), rs.getString(10)))
                .list();
    }

    private static Query bookingQuery(String agencyCode, int reportUser, BookingReportRequest request) {
        StringBuilder from = new StringBuilder("""
                 FROM TT_TS_FLIGHT_BOOK FB
                JOIN TT_TS_FB_INVOICE_DETAIL FI ON FB.FB_BOOKING_REF_NO = FI.FB_BOOKING_REF_NO
                JOIN TT_TS_FB_SEGMENT_DETAIL FS ON FB.FB_BOOKING_REF_NO = FS.FB_BOOKING_REF_NO
                JOIN TT_TS_AGENT_ORDER AO ON FB.ORDER_ID = AO.ORDER_ID
                JOIN TT_TS_AGENT_ORDER_CUSTOMER AC ON AO.ID = AC.ID
                JOIN TT_TS_AGENT_ORDER_PRODUCT_REF APR ON AO.ID = APR.ID
                JOIN TT_USER U ON FB.CREATED_BY = U.USER_ID
                JOIN TT_TS_FB_PASSENGER_DETAIL FBPD ON FB.FB_BOOKING_REF_NO = FBPD.FB_BOOKING_REF_NO
                JOIN TT_TS_FB_PAX_SEG_BOOK_DETAIL FBSBD ON FB.FB_BOOKING_REF_NO = FBSBD.FB_BOOKING_REF_NO
                JOIN TT_ENUM_VALUES EV ON EV.TYPE_NAME = 'BOOKING_STATUS' AND EV.INT_CODE = FB.BOOKING_STATUS
                WHERE APR.ORDER_TYPE = 0 AND AO.AGENCY_ID = ? AND FB.CREATED_BY = ?
                  AND FB.CREATION_TIME BETWEEN ? AND ?""");
        List<Object> params = new ArrayList<>(List.of(agencyCode, reportUser,
                request.fromBookingDate() + " 00:00:00", request.toBookingDate() + " 23:59:59"));
        add(from, params, request.invoiceNo(), " AND FI.INVOICE_NUMBER = ?");
        add(from, params, request.ticketNumber(), " AND FBSBD.TICKET_NO = ?");
        if (notBlank(request.clientName())) {
            from.append(" AND CONCAT(AC.FIRST_NAME, ' ', AC.LAST_NAME) LIKE ?");
            params.add(likePrefix(request.clientName()));
        }
        add(from, params, request.email(), " AND AC.EMAIL_ID = ?");
        if (notBlank(request.phoneNumber())) {
            String phone = request.phoneNumber();
            add(from, params, phone.contains("-") ? phone.substring(phone.indexOf('-') + 1) : phone, " AND AC.MOBILE_NO = ?");
        }
        add(from, params, request.bookingRef(), " AND FB.FB_BOOKING_REF_NO = ?");
        add(from, params, request.startTripDate(), " AND DATE(FS.TRAVEL_DATE) = ?");
        add(from, params, request.endTripDate(), " AND DATE(FS.TRAVEL_DATE) = ?");
        add(from, params, request.airlinePNR(), " AND FS.AIRLINE_PNR = ?");
        if (request.ticketStatusId() != null) {
            from.append(" AND FB.BOOKING_STATUS = ?");
            params.add(request.ticketStatusId());
        }
        return new Query(from.toString(), params);
    }

    // ================================================================ sales report

    /** {@code agent} limits to one agent's sales (FB.CREATED_BY) when not null. */
    public Long countSales(String agencyCode, Integer agent, SalesReportRequest request) {
        Query query = salesQuery(agencyCode, agent, request);
        return jdbc.sql("SELECT COUNT(*) FROM (" + query.from() + ") counted").params(query.params())
                .query(Long.class).single();
    }

    public List<SalesRaw> findSales(String agencyCode, Integer agent, SalesReportRequest request, Paging paging) {
        Query query = salesQuery(agencyCode, agent, request);
        String sql = """
                SELECT ANY_VALUE(X.NAME), X.CREATION_TIME, X.TRANSACTION_ID, X.SUPPLIER_NAME, ANY_VALUE(X.FIRST_NAME),
                       ANY_VALUE(X.ptp), ANY_VALUE(X.tolrev), ANY_VALUE(X.ttot), ANY_VALUE(X.INVOICE_NUMBER),
                       ANY_VALUE(X.currency)
                FROM (""" + query.from() + ") X"
                + " GROUP BY X.ID, X.CREATION_TIME, X.TRANSACTION_ID, X.SUPPLIER_NAME, X.ORDER_ID"
                + " ORDER BY X.CREATION_TIME DESC";
        List<Object> params = new ArrayList<>(query.params());
        sql = limit(sql, params, paging);
        return jdbc.sql(sql).params(params)
                .query((rs, i) -> new SalesRaw(rs.getString(1), JdbcTimes.timestamp(rs, 2), rs.getString(3),
                        rs.getString(4), rs.getString(5), rs.getDouble(6), rs.getDouble(7), rs.getDouble(8),
                        rs.getString(9), rs.getString(10)))
                .list();
    }

    /**
     * Two branches as legacy: bookings with BOOKING_TYPE 2 name the supplier on the booking, the others through the
     * search PCC. Only completed statuses count as sales.
     */
    private static Query salesQuery(String agencyCode, Integer agent, SalesReportRequest request) {
        String select = """
                SELECT CONCAT(AC.FIRST_NAME, ' ', AC.LAST_NAME) AS NAME, T.CREATION_TIME, T.TRANSACTION_ID, T.ORDER_ID,
                       T.ID, %s AS SUPPLIER_NAME, AO.ORDER_CURRENCY AS currency, U.FIRST_NAME, FI.ODEYSYS_FARE AS ptp,
                       FI.INVOICE_NUMBER,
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
                WHERE FB.BOOKING_TYPE %s AND FB.BOOKING_STATUS IN (2, 5, 6, 7, 9, 11, 19, 20, 21, 22)""";
        String first = select.formatted("FB.SUPPLIER_NAME",
                "INNER JOIN TT_TS_SUPPLIER S ON S.SUPPLIER_NAME = FB.SUPPLIER_NAME", "= 2");
        String second = select.formatted("S.SUPPLIER_NAME",
                "INNER JOIN TT_TS_SUPPLIER_CREDENTIAL SC ON SC.CREDENTIAL_ID = FI.SEARCH_PCC_ID"
                        + " INNER JOIN TT_TS_SUPPLIER S ON S.SUPPLIER_ID = SC.SUPPLIER_ID", "<> 2");

        StringBuilder filters = new StringBuilder(" AND AP.CREATION_TIME >= ? AND AP.CREATION_TIME <= ? AND AO.AGENCY_ID = ?");
        List<Object> branchParams = new ArrayList<>(List.of(request.invoiceFromDate() + " 00:00:00",
                request.invoiceToDate() + " 23:59:59", agencyCode));
        add(filters, branchParams, request.invoiceNumber(), " AND FI.INVOICE_NUMBER = ?");
        if (notBlank(request.customerName())) {
            filters.append(" AND CONCAT(AC.FIRST_NAME, ' ', AC.LAST_NAME) LIKE ?");
            branchParams.add(likePrefix(request.customerName()));
        }
        if (agent != null) {
            filters.append(" AND FB.CREATED_BY = ?");
            branchParams.add(agent);
        }
        add(filters, branchParams, request.transactionId(), " AND T.TRANSACTION_ID = ?");
        add(filters, branchParams, request.paymentDate(), " AND DATE(T.CREATION_TIME) = ?");

        List<Object> params = new ArrayList<>(branchParams);
        params.addAll(branchParams);
        return new Query(first + filters + " UNION " + second + filters, params);
    }

    // ================================================================ statement report

    public Long countStatement(String agencyCode, StatementReportRequest request) {
        Query query = statementQuery(agencyCode, request);
        return jdbc.sql("SELECT COUNT(*)" + query.from()).params(query.params()).query(Long.class).single();
    }

    /** When the statement table was last rebuilt; "" when unknown. */
    public String findStatementLastModTime() {
        return jdbc.sql("SELECT last_mod_time FROM REPORT_TIME WHERE report_name = 'NEW_STMT_REPORT' LIMIT 1")
                .query((rs, i) -> {
                    Timestamp time = JdbcTimes.timestamp(rs, 1);
                    return time == null ? "" : time.toString();
                })
                .optional().orElse("");
    }

    public List<StatementRaw> findStatement(String agencyCode, StatementReportRequest request, Paging paging) {
        Query query = statementQuery(agencyCode, request);
        String sql = """
                SELECT TOWTA.agencyName, TOWTA.branchName, TOWTA.OrgID, TOWTA.creationTime, TOWTA.productName,
                       TOWTA.transactionId, TOWTA.amount, TOWTA.transtype, TOWTA.WalletBalance, TOWTA.Status,
                       TOWTA.PnrNumber, TOWTA.TicketNumber, TOWTA.Route, TOWTA.PaxName, TOWTA.TotalPayable,
                       TOWTA.Discount, TOWTA.AirlineCode, COALESCE(U_FB.FIRST_NAME, U_TT.FIRST_NAME)""" + query.from()
                + " ORDER BY TOWTA.creationTime";
        List<Object> params = new ArrayList<>(query.params());
        sql = limit(sql, params, paging);
        List<StatementRaw> rows = new ArrayList<>();
        jdbc.sql(sql).params(params).query(rs -> {
            Timestamp issued = JdbcTimes.timestamp(rs, 4);
            float amount = rs.getFloat(7);
            int type = rs.getInt(8);
            Object wallet = rs.getObject(9);
            rows.add(new StatementRaw(rs.getString(1), rs.getString(2), rs.getString(3), issued, rs.getString(5),
                    rs.getString(6), amount, type, wallet == null ? null : rs.getFloat(9), rs.getString(10),
                    rs.getString(11), rs.getString(12), rs.getString(13), rs.getString(14), rs.getString(15),
                    rs.getString(16), rs.getString(17), rs.getString(18)));
        });
        return rows;
    }

    /** The agency's statement (legacy shows the whole agency statement to all its users). */
    private static Query statementQuery(String agencyCode, StatementReportRequest request) {
        StringBuilder from = new StringBuilder("""
                 FROM NEW_STMT_REPORT TOWTA
                INNER JOIN TT_TS_TRANSACTION TT ON TOWTA.transactionId = TT.TRANSACTION_ID
                LEFT JOIN TT_TS_FLIGHT_BOOK FB ON FB.ID = (SELECT MAX(FB2.ID) FROM TT_TS_FLIGHT_BOOK FB2 WHERE FB2.ORDER_ID = TT.ORDER_ID)
                LEFT JOIN TT_USER U_FB ON U_FB.USER_ID = FB.LOGIN_ID
                LEFT JOIN TT_USER U_TT ON U_TT.USER_ID = TT.USER_ID
                WHERE TOWTA.OrgID = ? AND TOWTA.creationTime BETWEEN ? AND ?""");
        List<Object> params = new ArrayList<>(List.of(agencyCode, request.invoiceFromDate() + " 00:00:00",
                request.invoiceToDate() + " 23:59:59"));
        add(from, params, request.passengerName(), " AND TOWTA.PaxName = ?");
        add(from, params, request.bookingRef(), " AND TOWTA.transactionId = ?");
        return new Query(from.toString(), params);
    }

    // ================================================================ total due report

    public Long countTotalDue(String agencyCode, Integer userId, TotalDueRequest request) {
        Query query = totalDueQuery(agencyCode, userId, request);
        return jdbc.sql("SELECT COUNT(*) FROM (" + totalDueSelect(query) + ") counted").params(query.params())
                .query(Long.class).single();
    }

    public List<TotalDueRaw> findTotalDue(String agencyCode, Integer userId, TotalDueRequest request, Paging paging) {
        Query query = totalDueQuery(agencyCode, userId, request);
        String sql = totalDueSelect(query) + " ORDER BY createddate DESC";
        List<Object> params = new ArrayList<>(query.params());
        sql = limit(sql, params, paging);
        return jdbc.sql(sql).params(params)
                .query((rs, i) -> new TotalDueRaw(JdbcTimes.timestamp(rs, 1), rs.getString(2), rs.getString(3),
                        rs.getFloat(5), rs.getString(7), rs.getString(8), rs.getString(9)))
                .list();
    }

    private static String totalDueSelect(Query query) {
        return """
                SELECT A.CREATION_TIME AS createddate, CONCAT(C.FIRST_NAME, ' ', C.LAST_NAME) AS custname,
                       A.BOOKING_REF_NO AS ref, COALESCE(D.SP_PNR, '') AS sppnr, B.ODEYSYS_FARE AS amount,
                       E.ORDER_ID AS orderid, B.INVOICE_NUMBER AS invoiceNo, ANY_VALUE(O.ORDER_CURRENCY) AS currency,
                       ANY_VALUE(O.BRANCH_ID) AS branchId""" + query.from()
                + " GROUP BY createddate, invoiceNo, custname, ref, sppnr, amount, orderid";
    }

    /** The user's own retail flight bookings in the due statuses (legacy: every user sees only their own). */
    private static Query totalDueQuery(String agencyCode, Integer userId, TotalDueRequest request) {
        StringBuilder from = new StringBuilder("""
                 FROM TT_TS_AGENT_ORDER_PRODUCT_REF A
                INNER JOIN TT_TS_FB_INVOICE_DETAIL B ON A.BOOKING_REF_NO = B.FB_BOOKING_REF_NO
                INNER JOIN TT_TS_AGENT_ORDER_CUSTOMER C ON A.ID = C.ID
                INNER JOIN TT_TS_FB_SEGMENT_DETAIL D ON A.BOOKING_REF_NO = D.FB_BOOKING_REF_NO
                INNER JOIN TT_TS_AGENT_ORDER O ON O.ID = C.ID
                INNER JOIN TT_TS_FLIGHT_BOOK E ON E.ORDER_ID = O.ORDER_ID AND E.BOOKING_STATUS IN (2, 5, 7, 8, 9, 20, 23)
                WHERE A.CREATION_TIME BETWEEN ? AND ? AND C.CUSTOMER_TYPE = 0 AND A.ORDER_TYPE = 0
                  AND O.AGENCY_ID = ? AND E.CREATED_BY = ?""");
        List<Object> params = new ArrayList<>(List.of(request.invoiceFromDate() + " 00:00:00",
                request.invoiceToDate() + " 23:59:59", agencyCode, userId));
        add(from, params, request.invoiceNumber(), " AND B.INVOICE_NUMBER = ?");
        if (notBlank(request.customerName())) {
            from.append(" AND CONCAT(C.FIRST_NAME, ' ', C.LAST_NAME) LIKE ?");
            params.add(likePrefix(request.customerName()));
        }
        add(from, params, request.bookingReference(), " AND A.BOOKING_REF_NO = ?");
        return new Query(from.toString(), params);
    }

    // ================================================================ staff

    public Integer countStaff(int agentId, int groupId) {
        return jdbc.sql("SELECT COUNT(*) FROM TT_TS_AGENT_STAFF WHERE USER_ID = ? AND ORGANIZATION_ID = ?")
                .params(agentId, groupId).query(Integer.class).single();
    }

    // ================================================================ helpers

    private record Query(String from, List<Object> params) {
    }

    private static String limit(String sql, List<Object> params, Paging paging) {
        if (!paging.active()) {
            return sql;
        }
        params.add(paging.offset());
        params.add(paging.size());
        return sql + " LIMIT ?, ?";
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

    private static String likePrefix(String value) {
        return value.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }
}
