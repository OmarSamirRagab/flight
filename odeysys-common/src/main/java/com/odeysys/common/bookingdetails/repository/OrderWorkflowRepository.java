package com.odeysys.common.bookingdetails.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

/** Reads and writes of an order's lock, its request notes and its place in the agents' queue. */
@Repository
@RequiredArgsConstructor
public class OrderWorkflowRepository {

    private static final String ORDER = """
            SELECT ID, ORDER_ID, AGENCY_ID, ORDER_TYPE, LOCKED_STATUS, LAST_LOCK_ACQUIRED_BY, LAST_MOD_TIME,
                   ODEYSYS_BOOKING_STATUS
            FROM TT_TS_AGENT_ORDER WHERE\s""";

    private final JdbcClient jdbc;

    public record OrderRow(int id, String orderId, String agencyId, int orderType, int lockedStatus,
            int lastLockAcquiredBy, Timestamp lastModTime, int bookingStatus) {}

    public record ProductRow(String bookingRefNo, int agentBookingStatus, int preAgentBookingStatus, int lockedStatus,
            int lockedReleasedBy, Timestamp lastModTime) {}

    /** A journey with the departure of its first flight; date and time are null without one. */
    public record DepartureRow(String origin, String destination, String marketingCarrier, String date,
            String time) {}

    /** {@code DOM_VALUE} and {@code INT_VALUE} of an airline rule, as text. */
    public record RuleHours(String international, String domestic) {}

    /** The order, locked until the end of the transaction so that sequences and toggles cannot collide. */
    public Optional<OrderRow> lockOrder(String orderId) {
        return order(ORDER + "ORDER_ID = ? FOR UPDATE", orderId);
    }

    /** As {@link #lockOrder(String)}, by {@code TT_TS_AGENT_ORDER.ID} (the frontend's contentId). */
    public Optional<OrderRow> lockOrder(int contentId) {
        return order(ORDER + "ID = ? FOR UPDATE", contentId);
    }

    private Optional<OrderRow> order(String sql, Object key) {
        return jdbc.sql(sql).param(key)
                .query((rs, i) -> new OrderRow(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getInt(4),
                        rs.getInt(5), rs.getInt(6), rs.getTimestamp(7), rs.getInt(8)))
                .optional();
    }

    /** The order's bookings that have a reference. */
    public List<ProductRow> products(int contentId) {
        return jdbc.sql("""
                        SELECT BOOKING_REF_NO, AGENT_BOOKING_STATUS, PRE_AGENT_BOOKING_STATUS, LOCKED_STATUS,
                               LOCKED_RELEASED_BY, LAST_MOD_TIME
                        FROM TT_TS_AGENT_ORDER_PRODUCT_REF WHERE ID = ? AND BOOKING_REF_NO IS NOT NULL
                        ORDER BY SEQUENCE, PRODUCT_TYPE""")
                .param(contentId)
                .query((rs, i) -> new ProductRow(rs.getString(1), rs.getInt(2), rs.getInt(3), rs.getInt(4),
                        rs.getInt(5), rs.getTimestamp(6)))
                .list();
    }

    // ---------------------------------------------------------------- lock

    public void updateOrderLock(int contentId, int status, int userId, Timestamp now) {
        jdbc.sql("UPDATE TT_TS_AGENT_ORDER SET LOCKED_STATUS = ?, LAST_LOCK_ACQUIRED_BY = ?, "
                + "LAST_LOCK_ACQUIRED_DATE = ? WHERE ID = ?").params(status, userId, now, contentId).update();
        jdbc.sql("""
                        INSERT INTO TT_TS_AGENT_ORDER_LOCK_HISTORY (ID, LOCK_SEQ, LOCKED_STATUS, LOCKED_DATE_TIME,
                            LOCKED_OR_RELASED_BY)
                        VALUES (?, ?, ?, ?, ?)""")
                .params(contentId, next("LOCK_SEQ", "TT_TS_AGENT_ORDER_LOCK_HISTORY", contentId), status, now, userId)
                .update();
    }

    public void updateProductLock(int contentId, String bookingRefNo, int status, int userId, Timestamp now) {
        jdbc.sql("""
                        UPDATE TT_TS_AGENT_ORDER_PRODUCT_REF SET LOCKED_STATUS = ?, LOCKED_RELEASED_BY = ?,
                            LOCK_ACQUIRED_RELEASED_DATE = ?, LAST_UPDATED_BY = ?
                        WHERE ID = ? AND BOOKING_REF_NO = ?""")
                .params(status, userId, now, userId, contentId, bookingRefNo).update();
        jdbc.sql("""
                        INSERT INTO TT_TS_AGENT_BOOKING_REF_LOCK_HIST (ID, LOCK_SEQ, BOOKING_REF_NO, LOCKED_STATUS,
                            LOCKED_DATE_TIME, LOCKED_OR_RELASED_BY)
                        VALUES (?, ?, ?, ?, ?, ?)""")
                .params(contentId, next("LOCK_SEQ", "TT_TS_AGENT_BOOKING_REF_LOCK_HIST", contentId), bookingRefNo,
                        status, now, userId)
                .update();
    }

    // ---------------------------------------------------------------- notes

    /** The flight booking's journeys; empty when the reference is not a flight booking of the order. */
    public List<DepartureRow> departures(String orderId, String bookingRefNo) {
        return jdbc.sql("""
                        SELECT S.ORIGIN, S.DESTINATION, S.MARKETING_CARRIER, L.DEPT_DATE, L.DEPT_TIME
                        FROM TT_TS_FLIGHT_BOOK F
                        JOIN TT_TS_FB_SEGMENT_DETAIL S ON S.ID = F.ID
                        LEFT JOIN TT_TS_FB_FLIGHTS_LEG_DETAIL L ON L.ID = S.ID AND L.SEGMENT_REF_NO = S.SEGMENT_NO
                             AND L.LEG_ORDER = 1
                        WHERE F.ORDER_ID = ? AND F.FB_BOOKING_REF_NO = ? ORDER BY S.SEGMENT_NO""")
                .params(orderId, bookingRefNo)
                .query((rs, i) -> new DepartureRow(rs.getString(1), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getString(5)))
                .list();
    }

    /** The airport's country id, empty when unknown. */
    public Optional<Integer> airportCountryId(String airportCode) {
        return jdbc.sql("SELECT COUNTRY_ID FROM TT_AIRPORT_DETAILS WHERE AIRPORT_CODE = ? LIMIT 1")
                .param(airportCode).query((rs, i) -> rs.getInt(1)).optional().filter(id -> id != 0);
    }

    /** Legacy {@code RULE_MAP_COUNTRY}: the airline's cancellation hours (rule type 3) for the agent's country. */
    public Optional<RuleHours> cancellationHours(String airlineCode, String countryId) {
        return jdbc.sql("""
                        SELECT RULE.INT_VALUE, RULE.DOM_VALUE FROM TT_TS_AIRLINE_RULES_MAP RULE
                        JOIN TT_TS_AIRLINES AIR ON AIR.CONTENT_ID = RULE.CONTENT_ID
                        JOIN TT_TS_AIRLINE_COUNTRY C ON C.CONTENT_ID = RULE.CONTENT_ID
                        WHERE RULE.RULE_TYPE = 3 AND AIR.AIRLINE_CODE = ? AND C.COUNTRY_ID = ? LIMIT 1""")
                .params(airlineCode, countryId)
                .query((rs, i) -> new RuleHours(rs.getString(1), rs.getString(2)))
                .optional();
    }

    public void insertNote(int contentId, int operationType, int userType, String text, String timeGmt, int userId,
                           int agentBookingStatus, String bookingRefNo, Timestamp now) {
        jdbc.sql("""
                        INSERT INTO TT_TS_AGENT_ORDER_LOG_NOTES (ID, LOG_SEQ, OPERATION_TYPE, LOGGED_USER_TYPE, NOTE_TEXT,
                            TIME_IN_GMT, CREATION_TIME, LOGGED_BY, LAST_MOD_TIME, LAST_MODIFIED_BY, AGENT_BOOKING_STATUS,
                            BOOKING_REFERENCE_NO, STATUS)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)""")
                .param(contentId).param(next("LOG_SEQ", "TT_TS_AGENT_ORDER_LOG_NOTES", contentId))
                .param(operationType).param(userType).param(text).param(timeGmt).param(now).param(userId).param(now)
                .param(userId).param(agentBookingStatus).param(bookingRefNo).update();
    }

    /** Marks a requested note of the booking as withdrawn; false when there is no such open note. */
    public boolean closeNote(int contentId, int logSeq, String bookingRefNo, int userId) {
        return jdbc.sql("""
                        UPDATE TT_TS_AGENT_ORDER_LOG_NOTES SET STATUS = 1, LAST_MOD_TIME = NOW(), LAST_MODIFIED_BY = ?
                        WHERE ID = ? AND LOG_SEQ = ? AND BOOKING_REFERENCE_NO = ? AND STATUS = 0""")
                .params(userId, contentId, logSeq, bookingRefNo).update() > 0;
    }

    public boolean hasNotes(int contentId) {
        return jdbc.sql("SELECT COUNT(*) FROM TT_TS_AGENT_ORDER_LOG_NOTES WHERE ID = ?").param(contentId)
                .query(Integer.class).single() > 0;
    }

    public void queueOrder(int contentId, int agentBookingStatus, Timestamp now) {
        jdbc.sql("UPDATE TT_TS_AGENT_ORDER SET PLACED_IN_QUEUE = 1, AGENT_BOOKING_STATUS = ?, LAST_MOD_TIME = ? "
                + "WHERE ID = ?").params(agentBookingStatus, now, contentId).update();
    }

    public void touchOrder(int contentId, Timestamp now) {
        jdbc.sql("UPDATE TT_TS_AGENT_ORDER SET LAST_MOD_TIME = ? WHERE ID = ?").params(now, contentId).update();
    }

    public void updateProductStatus(int contentId, String bookingRefNo, int preStatus, int status, int bookingStatus,
                                    int userId, Timestamp now) {
        jdbc.sql("""
                        UPDATE TT_TS_AGENT_ORDER_PRODUCT_REF SET PRE_AGENT_BOOKING_STATUS = ?, AGENT_BOOKING_STATUS = ?,
                            TTHREE_BOOKING_STATUS = ?, LAST_MOD_TIME = ?, LAST_UPDATED_BY = ?
                        WHERE ID = ? AND BOOKING_REF_NO = ?""")
                .params(preStatus, status, bookingStatus, now, userId, contentId, bookingRefNo).update();
    }

    public void insertQueueHistory(int contentId, String bookingRefNo, int status, int userId, Timestamp now) {
        int sequence = jdbc.sql("SELECT COALESCE(MAX(QUEUE_SEQ), 0) + 1 FROM TT_TS_BOOKING_QUEUE_HISTORY "
                + "WHERE BOOKING_REF_NO = ?").param(bookingRefNo).query(Integer.class).single();
        jdbc.sql("""
                        INSERT INTO TT_TS_BOOKING_QUEUE_HISTORY (ID, QUEUE_SEQ, BOOKING_REF_NO, AGENT_BOOKING_STATUS,
                            CREATION_TIME, CREATED_BY)
                        VALUES (?, ?, ?, ?, ?, ?)""")
                .params(contentId, sequence, bookingRefNo, status, now, userId).update();
    }

    /** @param column and {@code table} are constants of this class, never input */
    private int next(String column, String table, int contentId) {
        return jdbc.sql("SELECT COALESCE(MAX(" + column + "), 0) + 1 FROM " + table + " WHERE ID = ?")
                .param(contentId).query(Integer.class).single();
    }
}
