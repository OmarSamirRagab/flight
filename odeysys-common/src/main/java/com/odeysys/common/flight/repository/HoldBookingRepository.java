package com.odeysys.common.flight.repository;

import com.odeysys.common.flight.model.HoldBookingRows;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * SQL of a hold booking in the legacy tables: the agent order with its customer, product reference, log notes and
 * queue history, and the flight booking with its segments, passengers, passenger segments, legs, invoice, tax JSON,
 * NDC response and error rows. Row values are column name to value (every column legacy Hibernate wrote); the INSERT
 * is built from a fixed table and column names checked against {@code [A-Z0-9_]+}, values are always bound.
 */
@Repository
@RequiredArgsConstructor
public class HoldBookingRepository {

    /** The tables this repository inserts into. */
    public enum Table {
        TT_TS_AGENT_ORDER, TT_TS_AGENT_ORDER_PRODUCT_REF, TT_TS_AGENT_ORDER_CUSTOMER, TT_TS_FLIGHT_BOOK,
        TT_TS_FB_SEGMENT_DETAIL, TT_TS_FB_PASSENGER_DETAIL, TT_TS_FB_PAX_SEG_BOOK_DETAIL, TT_TS_FB_FLIGHTS_LEG_DETAIL,
        TT_TS_FB_INVOICE_DETAIL, TT_TS_FB_PASSENGER_SSR
    }

    private static final Pattern COLUMN = Pattern.compile("[A-Z0-9_]+");

    private final JdbcClient jdbc;

    /** Inserts a row whose {@code ID} is generated; @return the generated ID */
    public long insertReturningId(Table table, Map<String, Object> columns) {
        KeyHolder key = new GeneratedKeyHolder();
        statement(table, columns).update(key, "ID");
        Number id = key.getKey();
        if (id == null) {
            throw new IllegalStateException("No generated ID for " + table);
        }
        return id.longValue();
    }

    /** Inserts a child row under the parent {@code ID} (order or flight book). */
    public void insertChild(Table table, long parentId, Map<String, Object> columns) {
        Map<String, Object> withId = new LinkedHashMap<>();
        withId.put("ID", parentId);
        withId.putAll(columns);
        statement(table, withId).update();
    }

    private JdbcClient.StatementSpec statement(Table table, Map<String, Object> columns) {
        columns.keySet().forEach(column -> {
            if (!COLUMN.matcher(column).matches()) {
                throw new IllegalArgumentException("Bad column name " + column);
            }
        });
        String sql = "INSERT INTO " + table.name() + " (" + String.join(", ", columns.keySet()) + ") VALUES ("
                + columns.keySet().stream().map(c -> "?").collect(Collectors.joining(", ")) + ")";
        return jdbc.sql(sql).params(new ArrayList<>(columns.values()));
    }

    public void insertTaxBreakup(long flightBookId, String bookingRef, String json) {
        jdbc.sql("""
                        INSERT INTO TT_TS_FB_TAX_FEE_BREAKUP_JSON (FLIGHT_BOOK_ID, FB_BOOKING_REF_NO, TAX_FEE_BREAKUP)
                        VALUES (?, ?, ?)""")
                .params(flightBookId, bookingRef, json).update();
    }

    /** The extra and, when it has a code, its {@code TT_TS_FB_PASSENGER_SSR_CODE} row (legacy wrote the code only there). */
    public void insertExtra(long flightBookId, HoldBookingRows.ExtraRow extra) {
        Map<String, Object> row = extra.columns();
        insertChild(Table.TT_TS_FB_PASSENGER_SSR, flightBookId, row);
        if (extra.code() != null && !extra.code().isEmpty()) {
            jdbc.sql("""
                            INSERT INTO TT_TS_FB_PASSENGER_SSR_CODE (FLIGHT_BOOK_ID, PASSENGER_NO, LEG_NO, SSR_NO, SSR_CODE)
                            VALUES (?, ?, ?, ?, ?)""")
                    .params(flightBookId, row.get("PASSENGER_NO"), row.get("LEG_NO"), row.get("SSR_NO"), extra.code())
                    .update();
        }
    }

    public void insertNdcResponse(long flightBookId, String bookingRef) {
        jdbc.sql("INSERT INTO TT_TS_FB_NDC_RESPONSE (FLIGHT_BOOK_ID, FB_BOOKING_REF_NO, NDC_RESPONSE_ID) VALUES (?, ?, NULL)")
                .params(flightBookId, bookingRef).update();
    }

    // ---------------------------------------------------------------- after the supplier

    /** The booking columns legacy {@code updateBookingRecord} / {@code processDBDetailsFlight} changed. */
    public record BookUpdate(int bookingStatus, int transactionStatus, Timestamp lastTicketingDate,
                             String instanceId, String responseOrderId, Timestamp now) {
    }

    public int updateBook(long flightBookId, BookUpdate update) {
        return jdbc.sql("""
                        UPDATE TT_TS_FLIGHT_BOOK SET BOOKING_STATUS = ?, TRANSACTION_STATUS = ?,
                            LAST_TICKETING_DATE = COALESCE(?, LAST_TICKETING_DATE), LAST_TICKETING_DATE_ZONE = NULL,
                            INSTANCE_ID = ?, IS_BOOKED_FROM_UPLIFT = 1, IS_FAILED_THEN_BOOKED = 0, IS_MARKDOWN_CASE = 0,
                            RESPONSEORDERID = COALESCE(?, RESPONSEORDERID), LAST_MOD_TIME = ?
                        WHERE ID = ? AND BOOKING_STATUS = 0""")
                .params(update.bookingStatus(), update.transactionStatus(), update.lastTicketingDate(),
                        update.instanceId(), update.responseOrderId(), update.now(), flightBookId)
                .update();
    }

    /** Last resort when the full update failed: only the status, so the booking is never left at 0 silently. */
    public int updateBookStatusOnly(long flightBookId, int bookingStatus, Timestamp now) {
        return jdbc.sql("UPDATE TT_TS_FLIGHT_BOOK SET BOOKING_STATUS = ?, LAST_MOD_TIME = ? WHERE ID = ? AND BOOKING_STATUS = 0")
                .params(bookingStatus, now, flightBookId).update();
    }

    public void updateNdcResponse(long flightBookId, String bookingToken) {
        jdbc.sql("UPDATE TT_TS_FB_NDC_RESPONSE SET NDC_RESPONSE_ID = ? WHERE FLIGHT_BOOK_ID = ?")
                .params(bookingToken, flightBookId).update();
    }

    /** {@code pnr} / {@code gdsPnr} null keep the stored value, as legacy. */
    public void updateSegments(long flightBookId, int bookingStatus, String pnr, String gdsPnr, Timestamp now) {
        jdbc.sql("""
                        UPDATE TT_TS_FB_SEGMENT_DETAIL SET SSR_TOTAL_AMOUNT = COALESCE((SELECT i.SSR_AMOUNT
                                FROM TT_TS_FB_INVOICE_DETAIL i WHERE i.ID = ? AND i.VENDOR_SEQ = 1), 0), AIRLINE_PNR = COALESCE(?, AIRLINE_PNR),
                            SP_PNR = COALESCE(?, SP_PNR), UNIVERSAL_RECORD_LOCATOR = COALESCE(UNIVERSAL_RECORD_LOCATOR, ''),
                            RESERVATION_RECORD_LOCATOR = COALESCE(RESERVATION_RECORD_LOCATOR, ''),
                            BOOKING_STATUS = ?, LAST_MOD_TIME = ?
                        WHERE ID = ?""")
                .params(flightBookId, pnr, gdsPnr, bookingStatus, now, flightBookId).update();
    }

    /** The passengers' tickets and extras. */
    public void updatePaxSegments(long flightBookId, int bookingStatus) {
        jdbc.sql("UPDATE TT_TS_FB_PAX_SEG_BOOK_DETAIL SET TICKET_BOOKING_STATUS = ? WHERE ID = ?")
                .params(bookingStatus, flightBookId).update();
        jdbc.sql("UPDATE TT_TS_FB_PASSENGER_SSR SET BOOKING_STATUS = ? WHERE ID = ?")
                .params(bookingStatus, flightBookId).update();
    }

    /** Legacy {@code processDBDetailsFlight} invoice part when the supplier answered (no payment on a hold). */
    public void updateInvoiceAnswered(long flightBookId, int credentialId) {
        jdbc.sql("""
                        UPDATE TT_TS_FB_INVOICE_DETAIL SET TRANSACTION_ID = '', SUPPLIER_APPROVAL_CODE = '',
                            TICKETING_PCC_ID = CASE WHEN TICKETING_PCC_ID = 0 THEN ? ELSE TICKETING_PCC_ID END
                        WHERE ID = ?""")
                .params(credentialId, flightBookId).update();
    }

    public Optional<String> findInvoiceTransactionId(long flightBookId) {
        return jdbc.sql("SELECT TRANSACTION_ID FROM TT_TS_FB_INVOICE_DETAIL WHERE ID = ? AND VENDOR_SEQ = 1")
                .param(flightBookId).query(String.class).optional();
    }

    public void insertError(long flightBookId, String bookingRef, String code, String message, Timestamp now) {
        jdbc.sql("""
                        INSERT INTO TT_TS_FB_ERROR_DETAILS (ID, FB_BOOKING_REF_NO, SEGMENT_REF_NO, ERROR_SEQUENCE,
                            BOOKING_ERROR_CODE, BOOKING_ERROR_MSG, LAST_MOD_TIME)
                        VALUES (?, ?, 1, 1, ?, ?, ?)""")
                .params(flightBookId, bookingRef, code, message, now).update();
    }

    /** Legacy {@code GET_AGENT_ORDER_LOG_NOTES}: the last {@code LOG_SEQ} of the order, 0 when none. */
    public int findLastLogSeq(long orderPk) {
        return jdbc.sql("SELECT COALESCE(MAX(LOG_SEQ), 0) FROM TT_TS_AGENT_ORDER_LOG_NOTES WHERE ID = ?")
                .param(orderPk).query(Integer.class).single();
    }

    public void insertLogNote(long orderPk, int logSeq, int operationType, String note, String timeGmt,
                              Timestamp now) {
        jdbc.sql("""
                        INSERT INTO TT_TS_AGENT_ORDER_LOG_NOTES (ID, LOG_SEQ, OPERATION_TYPE, LOGGED_USER_TYPE, NOTE_TEXT,
                            TIME_IN_GMT, CREATION_TIME, LOGGED_BY, LAST_MOD_TIME, LAST_MODIFIED_BY, AGENT_BOOKING_STATUS,
                            BOOKING_REFERENCE_NO, STATUS)
                        VALUES (?, ?, ?, 5, ?, ?, ?, 0, ?, 0, 0, NULL, 0)""")
                .params(orderPk, logSeq, operationType, note, timeGmt, now, now).update();
    }

    /** Legacy {@code FlightBookingManager.updateAgentModalStatus} on the order. */
    public void updateOrderStatus(long orderPk, int bookingStatus, Timestamp paymentDueDate, BigDecimal orderTotal) {
        jdbc.sql("""
                        UPDATE TT_TS_AGENT_ORDER SET PLACED_IN_QUEUE = 1, AGENT_BOOKING_STATUS = ?, PAYMENT_DUE_DATE = ?,
                            ORDER_STATUS = ?, ORDER_TOTAL = ?
                        WHERE ID = ?""")
                .params(bookingStatus, paymentDueDate, bookingStatus, orderTotal, orderPk).update();
    }

    public void updateProductRef(long orderPk, String bookingRef, int bookingStatus, String transactionId,
                                 int userId, Timestamp now) {
        jdbc.sql("""
                        UPDATE TT_TS_AGENT_ORDER_PRODUCT_REF SET BOOKING_REF_NO = ?, AGENT_BOOKING_STATUS = ?,
                            TTHREE_BOOKING_STATUS = 0, TRANSACTION_ID = ?, LAST_MOD_TIME = ?, LAST_UPDATED_BY = ?
                        WHERE ID = ? AND SEQUENCE = 1 AND PRODUCT_TYPE = 0""")
                .params(bookingRef, bookingStatus, transactionId, now, userId, orderPk).update();
    }

    public void insertQueueHistory(long orderPk, String bookingRef, int bookingStatus, int createdBy, Timestamp now) {
        jdbc.sql("""
                        INSERT INTO TT_TS_BOOKING_QUEUE_HISTORY (ID, QUEUE_SEQ, BOOKING_REF_NO, AGENT_BOOKING_STATUS,
                            CREATION_TIME, CREATED_BY)
                        VALUES (?, 1, ?, ?, ?, ?)""")
                .params(orderPk, bookingRef, bookingStatus, now, createdBy).update();
    }

    public List<Integer> findBookingStatus(long flightBookId) {
        return jdbc.sql("SELECT BOOKING_STATUS FROM TT_TS_FLIGHT_BOOK WHERE ID = ?").param(flightBookId)
                .query(Integer.class).list();
    }
}
