package com.odeysys.admin.booking.repository;

import com.odeysys.admin.booking.dto.BookingSearchRequest;
import com.odeysys.admin.common.repository.Page;
import com.odeysys.admin.report.repository.ReportOwners;
import com.odeysys.common.jdbc.JdbcTimes;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * SQL of the admin booking search, in place of legacy's procedure {@code BOOKING_SEARCH_PRC}. Every value is a bound
 * parameter.
 */
@Repository
@RequiredArgsConstructor
public class BookingSearchRepository {

    /** The order's first client; an order without one is not listed, as legacy. */
    private static final String FROM = """
             FROM TT_TS_AGENT_ORDER o
            JOIN TT_TS_AGENT_ORDER_CUSTOMER c ON c.ID = o.ID
                 AND c.CUSTOMER_SEQ = (SELECT MIN(f.CUSTOMER_SEQ) FROM TT_TS_AGENT_ORDER_CUSTOMER f WHERE f.ID = o.ID)
            WHERE o.BRANCH_ID IN (""";

    private final JdbcClient jdbc;

    public record OrderRow(String orderId, String branchName, String agencyName, String clientName, Timestamp created,
                           String creatorAlias, Integer lockStatus, String lockHolder) {
    }

    private record Query(String sql, List<Object> params) {
    }

    public long count(BookingSearchRequest request, Collection<String> branchCodes, LocalDate from, LocalDate to) {
        if (branchCodes.isEmpty()) {
            return 0;
        }
        Query query = query(request, branchCodes, from, to);
        return jdbc.sql("SELECT COUNT(*)" + query.sql()).params(query.params()).query(Long.class).single();
    }

    /** Newest first. */
    public List<OrderRow> find(BookingSearchRequest request, Collection<String> branchCodes, LocalDate from, LocalDate to,
                               Page page) {
        if (branchCodes.isEmpty()) {
            return List.of();
        }
        Query query = query(request, branchCodes, from, to);
        List<Object> params = new ArrayList<>(query.params());
        String sql = page.limit("SELECT o.ORDER_ID, " + groupName("o.BRANCH_ID") + ", " + groupName("o.AGENCY_ID") + """
                , CONCAT_WS(' ', c.FIRST_NAME, c.LAST_NAME), o.CREATION_TIME,
                (SELECT u.USER_ALIAS FROM TT_USER u WHERE u.USER_ID = o.CREATED_BY), o.LOCKED_STATUS,
                (SELECT u.FIRST_NAME FROM TT_USER u WHERE u.USER_ID = o.LAST_LOCK_ACQUIRED_BY)"""
                + query.sql() + " ORDER BY o.CREATION_TIME DESC, o.ID DESC", params);
        return jdbc.sql(sql).params(params)
                .query((rs, i) -> new OrderRow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        JdbcTimes.timestamp(rs, 5), rs.getString(6), rs.getObject(7, Integer.class), rs.getString(8)))
                .list();
    }

    /** Organization code of the order's branch. */
    public Optional<String> findBranchCode(String orderId) {
        return jdbc.sql("SELECT BRANCH_ID FROM TT_TS_AGENT_ORDER WHERE ORDER_ID = ?").param(orderId).query(String.class)
                .optional();
    }

    /** @param column a constant of this class, never input */
    private static String groupName(String column) {
        return "(SELECT MIN(g.GROUP_NAME) FROM TT_ORGANIZATION org JOIN TT_USER_GROUP g ON g.GROUP_ID = org.GROUP_ID"
                + " WHERE org.ORGANIZATION_ID = " + column + ")";
    }

    private static Query query(BookingSearchRequest request, Collection<String> branchCodes, LocalDate from, LocalDate to) {
        StringBuilder sql = new StringBuilder(FROM).append(marks(branchCodes)).append(')');
        List<Object> params = new ArrayList<>(branchCodes);
        agencies(sql, params, request.agencyIds());
        add(sql, params, request.orderId(), "o.ORDER_ID = ?");
        add(sql, params, request.clientEmail(), "c.EMAIL_ID = ?");
        if (filled(request.clientName())) {
            sql.append(" AND LOWER(CONCAT_WS(' ', c.FIRST_NAME, c.LAST_NAME)) LIKE LOWER(?)");
            params.add(escaped(request.clientName()) + "%");
        }
        bookings(sql, params, request);
        if (!flight(sql, params, request)) {
            sql.append(" AND o.CREATION_TIME >= ? AND o.CREATION_TIME < ?");
            params.add(from.atStartOfDay());
            params.add(to.plusDays(1).atStartOfDay());
        }
        if (request.paymentStatus() != null) {
            sql.append(" AND EXISTS (SELECT 1 FROM TT_TS_TRANSACTION t WHERE t.ORDER_ID = o.ORDER_ID"
                    + " AND t.CURRENT_PAYMENT_STATUS = ?)");
            params.add(request.paymentStatus());
        }
        return new Query(sql.toString(), params);
    }

    private static void agencies(StringBuilder sql, List<Object> params, List<Integer> agencyIds) {
        List<Integer> ids = agencyIds == null ? List.of() : agencyIds.stream().filter(Objects::nonNull).toList();
        if (ids.isEmpty() || ids.contains(ReportOwners.ALL_AGENCIES)) {
            return;
        }
        sql.append(" AND o.AGENCY_ID IN (SELECT org.ORGANIZATION_ID FROM TT_ORGANIZATION org")
                .append(" WHERE org.ORGANIZATION_TYPE = 3 AND org.GROUP_ID IN (").append(marks(ids)).append("))");
        params.addAll(ids);
    }

    /** One booking of the order that matches all of reference, status, refund id and invoice. */
    private static void bookings(StringBuilder sql, List<Object> params, BookingSearchRequest request) {
        StringBuilder booking = new StringBuilder();
        add(booking, params, request.bookingRef(), "p.BOOKING_REF_NO = ?");
        if (request.bookingStatus() != null) {
            booking.append(" AND p.AGENT_BOOKING_STATUS = ?");
            params.add(request.bookingStatus());
        }
        add(booking, params, request.refundId(), "EXISTS (SELECT 1 FROM REFUND_DETAILS r"
                + " WHERE r.BOOKING_REF_NO = p.BOOKING_REF_NO AND r.REFUND_ID = ?)");
        add(booking, params, request.invoiceNo(), "EXISTS (SELECT 1 FROM TT_TS_FB_INVOICE_DETAIL i"
                + " WHERE i.FB_BOOKING_REF_NO = p.BOOKING_REF_NO AND i.INVOICE_NUMBER = ?)");
        if (!booking.isEmpty()) {
            sql.append(" AND EXISTS (SELECT 1 FROM TT_TS_AGENT_ORDER_PRODUCT_REF p WHERE p.ID = o.ID").append(booking).append(')');
        }
    }

    /** Passenger, ticket and PNR; true when one was asked for: such a search looks at every day, as legacy. */
    private static boolean flight(StringBuilder sql, List<Object> params, BookingSearchRequest request) {
        StringBuilder flight = new StringBuilder();
        if (filled(request.paxFirstName()) || filled(request.paxLastName())) {
            flight.append(" AND EXISTS (SELECT 1 FROM TT_TS_FB_PASSENGER_DETAIL x WHERE x.ID = fb.ID");
            if (filled(request.paxFirstName())) {
                // "Ahmed" also finds "Ahmed Mohamed", not "Ahmedali"
                flight.append(" AND (LOWER(x.FIRST_NAME) = LOWER(?) OR LOWER(x.FIRST_NAME) LIKE LOWER(?))");
                params.add(request.paxFirstName().trim());
                params.add(escaped(request.paxFirstName()) + " %");
            }
            add(flight, params, request.paxLastName(), "LOWER(x.LAST_NAME) = LOWER(?)");
            flight.append(')');
        }
        add(flight, params, request.ticketNo(),
                "EXISTS (SELECT 1 FROM TT_TS_FB_PAX_SEG_BOOK_DETAIL k WHERE k.ID = fb.ID AND k.TICKET_NO = ?)");
        if (filled(request.airlinePNR())) {
            flight.append(" AND EXISTS (SELECT 1 FROM TT_TS_FB_SEGMENT_DETAIL s WHERE s.ID = fb.ID"
                    + " AND (s.AIRLINE_PNR = ? OR s.SP_PNR = ?))");
            params.add(request.airlinePNR().trim());
            params.add(request.airlinePNR().trim());
        }
        if (flight.isEmpty()) {
            return false;
        }
        sql.append(" AND EXISTS (SELECT 1 FROM TT_TS_FLIGHT_BOOK fb WHERE fb.ORDER_ID = o.ORDER_ID").append(flight).append(')');
        return true;
    }

    private static void add(StringBuilder sql, List<Object> params, String value, String condition) {
        if (filled(value)) {
            sql.append(" AND ").append(condition);
            params.add(value.trim());
        }
    }

    private static boolean filled(String value) {
        return value != null && !value.isBlank();
    }

    private static String escaped(String text) {
        return text.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static String marks(Collection<?> values) {
        return String.join(", ", Collections.nCopies(values.size(), "?"));
    }
}
