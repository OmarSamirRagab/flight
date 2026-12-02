package com.odeysys.portal.report;

import com.odeysys.common.jdbc.JdbcTimes;
import com.odeysys.common.web.PaginatedResponse;
import com.odeysys.portal.auth.session.AgentRoles;
import com.odeysys.portal.auth.session.PortalSessionUser;
import com.odeysys.portal.report.ReportDtos.BookingReportRequest;
import com.odeysys.portal.report.ReportDtos.BookingReportRow;
import com.odeysys.portal.report.ReportDtos.SalesPage;
import com.odeysys.portal.report.ReportDtos.SalesReportRequest;
import com.odeysys.portal.report.ReportDtos.SalesReportRow;
import com.odeysys.portal.report.ReportDtos.StatementPage;
import com.odeysys.portal.report.ReportDtos.StatementReportRequest;
import com.odeysys.portal.report.ReportDtos.StatementRow;
import com.odeysys.portal.report.ReportDtos.TotalDueRequest;
import com.odeysys.portal.report.ReportDtos.TotalDueRow;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * The agent's reports. Port of legacy {@code BookingReportApplicationService}, {@code SalesReportsApplicationService},
 * {@code StatementReportApplicationService} and {@code ReportsApplicationServiceCommonImpl} (same tables, filters,
 * visibility and number formats). Every filter is a bound parameter (legacy concatenated all of them). An
 * {@code agentId} filter is honoured only for staff of the caller's agency, and plain agents only see their own data.
 */
@Service
@RequiredArgsConstructor
public class ReportService {

    private static final DateTimeFormatter DAY_MONTH_YEAR = DateTimeFormatter.ofPattern("dd-MM-yyyy");

    private final JdbcClient jdbc;

    /** Pagination as legacy: 1-based; page or size 0 = everything. */
    public record Paging(int page, int size) {
        boolean active() {
            return page > 0 && size > 0;
        }

        int offset() {
            return (page - 1) * size;
        }

        static Paging none() {
            return new Paging(0, 0);
        }
    }

    // ================================================================ booking report

    /** Internal row with the extra columns the spreadsheet shows. */
    public record BookingData(BookingReportRow row, String customerType, Timestamp bookingTime, Timestamp tripStart) {
    }

    public PaginatedResponse<BookingReportRow> bookingReport(PortalSessionUser user, BookingReportRequest request, Paging paging) {
        Query query = bookingQuery(user, request);
        Long total = jdbc.sql("SELECT COUNT(DISTINCT FB.FB_BOOKING_REF_NO)" + query.from()).params(query.params())
                .query(Long.class).single();
        return new PaginatedResponse<>(bookingRows(query, paging).stream().map(BookingData::row).toList(),
                total == null ? 0 : total);
    }

    public List<BookingData> bookingReportAll(PortalSessionUser user, BookingReportRequest request) {
        return bookingRows(bookingQuery(user, request), Paging.none());
    }

    private List<BookingData> bookingRows(Query query, Paging paging) {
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
                .query((rs, i) -> {
                    Timestamp created = JdbcTimes.timestamp(rs, 3);
                    Timestamp trip = JdbcTimes.timestamp(rs, 5);
                    return new BookingData(new BookingReportRow(rs.getString(1), rs.getString(9), rs.getString(10),
                            rs.getString(2), day(created), day(trip), rs.getInt(6), rs.getString(7), rs.getString(8)),
                            rs.getString(4), created, trip);
                })
                .list();
    }

    private Query bookingQuery(PortalSessionUser user, BookingReportRequest request) {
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
        List<Object> params = new ArrayList<>(List.of(user.getAgencyCode(), reportUser(user, request.agentId()),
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

    public record SalesData(SalesReportRow row, Timestamp paymentTime, String currency, double payable, double markup,
                            double sales) {
    }

    public SalesPage salesReport(PortalSessionUser user, SalesReportRequest request, Paging paging) {
        Query query = salesQuery(user, request);
        Long total = jdbc.sql("SELECT COUNT(*) FROM (" + query.from() + ") counted").params(query.params())
                .query(Long.class).single();
        List<SalesData> rows = salesRows(user, query, paging);
        double pageTotal = rows.stream().mapToDouble(SalesData::sales).sum();
        return new SalesPage(rows.stream().map(SalesData::row).toList(), total == null ? 0 : total, round3(pageTotal));
    }

    public List<SalesData> salesReportAll(PortalSessionUser user, SalesReportRequest request) {
        return salesRows(user, salesQuery(user, request), Paging.none());
    }

    private List<SalesData> salesRows(PortalSessionUser user, Query query, Paging paging) {
        String sql = """
                SELECT ANY_VALUE(X.NAME), X.CREATION_TIME, X.TRANSACTION_ID, X.SUPPLIER_NAME, ANY_VALUE(X.FIRST_NAME),
                       ANY_VALUE(X.ptp), ANY_VALUE(X.tolrev), ANY_VALUE(X.ttot), ANY_VALUE(X.INVOICE_NUMBER),
                       ANY_VALUE(X.currency)
                FROM (""" + query.from() + ") X"
                + " GROUP BY X.ID, X.CREATION_TIME, X.TRANSACTION_ID, X.SUPPLIER_NAME, X.ORDER_ID"
                + " ORDER BY X.CREATION_TIME DESC";
        List<Object> params = new ArrayList<>(query.params());
        sql = limit(sql, params, paging);
        boolean admin = !AgentRoles.isPlainAgent(user);
        return jdbc.sql(sql).params(params)
                .query((rs, i) -> {
                    double payable = rs.getDouble(6);
                    double markup = rs.getDouble(7);
                    double sales = rs.getDouble(8);
                    Timestamp paid = JdbcTimes.timestamp(rs, 2);
                    return new SalesData(new SalesReportRow(rs.getString(1), day(paid), rs.getString(3),
                            rs.getString(9), rs.getString(4),
                            admin ? rs.getString(5) : null, admin ? round3(payable) : null,
                            admin ? round3(markup) : null, admin ? round3(sales) : null),
                            paid, rs.getString(10), payable, markup, sales);
                })
                .list();
    }

    /**
     * Two branches as legacy: bookings with BOOKING_TYPE 2 name the supplier on the booking, the others through the
     * search PCC. Only completed statuses count as sales.
     */
    private Query salesQuery(PortalSessionUser user, SalesReportRequest request) {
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
                request.invoiceToDate() + " 23:59:59", user.getAgencyCode()));
        add(filters, branchParams, request.invoiceNumber(), " AND FI.INVOICE_NUMBER = ?");
        if (notBlank(request.customerName())) {
            filters.append(" AND CONCAT(AC.FIRST_NAME, ' ', AC.LAST_NAME) LIKE ?");
            branchParams.add(likePrefix(request.customerName()));
        }
        // Agency admins see the whole agency (or one agent of it); plain agents their own sales.
        Integer agent = AgentRoles.isPlainAgent(user) ? Integer.valueOf(user.getUserId())
                : (request.agentId() != null && request.agentId() > 0 && isOwnStaff(user, request.agentId()) ? request.agentId() : null);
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

    public record StatementData(StatementRow row, Timestamp issued, String orgId, double amount, int type) {
    }

    public StatementPage statementReport(PortalSessionUser user, StatementReportRequest request, Paging paging) {
        Query query = statementQuery(user, request);
        Long total = jdbc.sql("SELECT COUNT(*)" + query.from()).params(query.params()).query(Long.class).single();
        String lastModTime = jdbc.sql("SELECT last_mod_time FROM REPORT_TIME WHERE report_name = 'NEW_STMT_REPORT' LIMIT 1")
                .query((rs, i) -> {
                    Timestamp time = JdbcTimes.timestamp(rs, 1);
                    return time == null ? "" : time.toString();
                })
                .optional().orElse("");
        return new StatementPage(statementRows(query, paging).stream().map(StatementData::row).toList(),
                total == null ? 0 : total, lastModTime);
    }

    public List<StatementData> statementReportAll(PortalSessionUser user, StatementReportRequest request) {
        return statementRows(statementQuery(user, request), Paging.none());
    }

    private List<StatementData> statementRows(Query query, Paging paging) {
        String sql = """
                SELECT TOWTA.agencyName, TOWTA.branchName, TOWTA.OrgID, TOWTA.creationTime, TOWTA.productName,
                       TOWTA.transactionId, TOWTA.amount, TOWTA.transtype, TOWTA.WalletBalance, TOWTA.Status,
                       TOWTA.PnrNumber, TOWTA.TicketNumber, TOWTA.Route, TOWTA.PaxName, TOWTA.TotalPayable,
                       TOWTA.Discount, TOWTA.AirlineCode, COALESCE(U_FB.FIRST_NAME, U_TT.FIRST_NAME)""" + query.from()
                + " ORDER BY TOWTA.creationTime";
        List<Object> params = new ArrayList<>(query.params());
        sql = limit(sql, params, paging);
        SimpleDateFormat issueFormat = new SimpleDateFormat("dd-M-yyyy hh:mm:ss");
        List<StatementData> rows = new ArrayList<>();
        jdbc.sql(sql).params(params).query(rs -> {
            Timestamp issued = JdbcTimes.timestamp(rs, 4);
            float amount = rs.getFloat(7);
            int type = rs.getInt(8);
            // Legacy: type 0 is a debit (credit null); any other type is a credit (debit 0.0).
            Double debit = type == 0 ? asDouble(amount) : 0.0;
            Double credit = type == 0 ? null : asDouble(amount);
            Object wallet = rs.getObject(9);
            StatementRow row = new StatementRow(rows.size() + 1, rs.getString(2), rs.getString(1),
                    rs.getString(5), issued == null ? null : issueFormat.format(issued), rs.getString(14),
                    rs.getString(11), rs.getString(12), rs.getString(10), rs.getString(6), rs.getString(18),
                    rs.getString(13), parseOrNull(rs.getString(15)), parseOrZero(rs.getString(16)),
                    wallet == null ? null : asDouble(rs.getFloat(9)), rs.getString(17), debit, credit);
            rows.add(new StatementData(row, issued, rs.getString(3), amount, type));
        });
        return rows;
    }

    /** The agency's statement (legacy shows the whole agency statement to all its users). */
    private Query statementQuery(PortalSessionUser user, StatementReportRequest request) {
        StringBuilder from = new StringBuilder("""
                 FROM NEW_STMT_REPORT TOWTA
                INNER JOIN TT_TS_TRANSACTION TT ON TOWTA.transactionId = TT.TRANSACTION_ID
                LEFT JOIN TT_TS_FLIGHT_BOOK FB ON FB.ID = (SELECT MAX(FB2.ID) FROM TT_TS_FLIGHT_BOOK FB2 WHERE FB2.ORDER_ID = TT.ORDER_ID)
                LEFT JOIN TT_USER U_FB ON U_FB.USER_ID = FB.LOGIN_ID
                LEFT JOIN TT_USER U_TT ON U_TT.USER_ID = TT.USER_ID
                WHERE TOWTA.OrgID = ? AND TOWTA.creationTime BETWEEN ? AND ?""");
        List<Object> params = new ArrayList<>(List.of(user.getAgencyCode(), request.invoiceFromDate() + " 00:00:00",
                request.invoiceToDate() + " 23:59:59"));
        add(from, params, request.passengerName(), " AND TOWTA.PaxName = ?");
        add(from, params, request.bookingRef(), " AND TOWTA.transactionId = ?");
        return new Query(from.toString(), params);
    }

    // ================================================================ total due report

    public record TotalDueData(TotalDueRow row, Timestamp invoiceTime, double amount) {
    }

    public PaginatedResponse<TotalDueRow> totalDueReport(PortalSessionUser user, TotalDueRequest request, Paging paging) {
        Query query = totalDueQuery(user, request);
        Long total = jdbc.sql("SELECT COUNT(*) FROM (" + totalDueSelect(query) + ") counted").params(query.params())
                .query(Long.class).single();
        return new PaginatedResponse<>(totalDueRows(user, query, paging).stream().map(TotalDueData::row).toList(),
                total == null ? 0 : total);
    }

    public List<TotalDueData> totalDueReportAll(PortalSessionUser user, TotalDueRequest request) {
        return totalDueRows(user, totalDueQuery(user, request), Paging.none());
    }

    private static String totalDueSelect(Query query) {
        return """
                SELECT A.CREATION_TIME AS createddate, CONCAT(C.FIRST_NAME, ' ', C.LAST_NAME) AS custname,
                       A.BOOKING_REF_NO AS ref, COALESCE(D.SP_PNR, '') AS sppnr, B.ODEYSYS_FARE AS amount,
                       E.ORDER_ID AS orderid, B.INVOICE_NUMBER AS invoiceNo, ANY_VALUE(O.ORDER_CURRENCY) AS currency,
                       ANY_VALUE(O.BRANCH_ID) AS branchId""" + query.from()
                + " GROUP BY createddate, invoiceNo, custname, ref, sppnr, amount, orderid";
    }

    private List<TotalDueData> totalDueRows(PortalSessionUser user, Query query, Paging paging) {
        String sql = totalDueSelect(query) + " ORDER BY createddate DESC";
        List<Object> params = new ArrayList<>(query.params());
        sql = limit(sql, params, paging);
        return jdbc.sql(sql).params(params)
                .query((rs, i) -> {
                    Timestamp invoiced = JdbcTimes.timestamp(rs, 1);
                    float amount = rs.getFloat(5);
                    String branchId = rs.getString(9);
                    String invoice = rs.getString(7);
                    return new TotalDueData(new TotalDueRow(
                            branchId == null || branchId.isBlank() ? "" : user.getBranchName(), user.getAgencyName(),
                            day(invoiced), invoice == null ? "" : invoice, rs.getString(2), rs.getString(3),
                            round3(amount), rs.getString(8), "Flight", "Retail"), invoiced, amount);
                })
                .list();
    }

    /** The user's own retail flight bookings in the due statuses (legacy: every user sees only their own). */
    private Query totalDueQuery(PortalSessionUser user, TotalDueRequest request) {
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
                request.invoiceToDate() + " 23:59:59", user.getAgencyCode(), user.getUserId()));
        add(from, params, request.invoiceNumber(), " AND B.INVOICE_NUMBER = ?");
        if (notBlank(request.customerName())) {
            from.append(" AND CONCAT(C.FIRST_NAME, ' ', C.LAST_NAME) LIKE ?");
            params.add(likePrefix(request.customerName()));
        }
        add(from, params, request.bookingReference(), " AND A.BOOKING_REF_NO = ?");
        return new Query(from.toString(), params);
    }

    // ================================================================ helpers

    private record Query(String from, List<Object> params) {
    }

    /** The agent a report is for: a requested colleague (admins only, same agency) or the caller. */
    private int reportUser(PortalSessionUser user, Integer agentId) {
        if (agentId != null && agentId > 0 && !AgentRoles.isPlainAgent(user) && isOwnStaff(user, agentId)) {
            return agentId;
        }
        return user.getUserId();
    }

    private boolean isOwnStaff(PortalSessionUser user, int agentId) {
        Integer count = jdbc.sql("SELECT COUNT(*) FROM TT_TS_AGENT_STAFF WHERE USER_ID = ? AND ORGANIZATION_ID = ?")
                .params(agentId, Integer.parseInt(user.getAgentId())).query(Integer.class).single();
        return count != null && count > 0;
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

    private static String day(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime().format(DAY_MONTH_YEAR);
    }

    /** Legacy {@code Double.valueOf(new DecimalFormat("0.000").format(x))}. */
    static Double round3(double value) {
        return BigDecimal.valueOf(value).setScale(3, RoundingMode.HALF_EVEN).doubleValue();
    }

    /** Legacy {@code Double.parseDouble(String.valueOf(float))}: the float's shortest decimal form. */
    private static Double asDouble(float value) {
        return Double.parseDouble(String.valueOf(value));
    }

    private static Double parseOrNull(String value) {
        try {
            return value == null || value.isBlank() ? null : Double.valueOf(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static double parseOrZero(String value) {
        Double parsed = parseOrNull(value);
        return parsed == null ? 0.0 : parsed;
    }
}
