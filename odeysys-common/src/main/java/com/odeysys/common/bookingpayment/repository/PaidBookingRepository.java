package com.odeysys.common.bookingpayment.repository;

import com.odeysys.common.flight.model.TicketOutcome;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Timestamp;

/**
 * SQL of the outcome of a paid booking: the columns legacy {@code updateBookingRecord} / {@code processDBDetailsFlight}
 * and {@code FlightBookingManager.updateAgentModalStatus} changed after the supplier answered.
 */
@Repository
@RequiredArgsConstructor
public class PaidBookingRepository {

    private final JdbcClient jdbc;

    /**
     * The booking's new status, only while it still has the status the payment started from.
     *
     * @param transactionStatus   1 success, 2 failed
     * @param supplierPaymentMode 1 cash, null keeps the stored one
     * @param responseOrderId     supplier booking token, null keeps the stored one
     */
    public int updateBook(long flightBookId, int openStatus, int bookingStatus, int transactionStatus,
                          Integer supplierPaymentMode, String instanceId, String responseOrderId, Timestamp now) {
        return jdbc.sql("""
                        UPDATE TT_TS_FLIGHT_BOOK SET BOOKING_STATUS = ?, TRANSACTION_STATUS = ?,
                            SUPPLIER_PAYMENT_MODE = COALESCE(?, SUPPLIER_PAYMENT_MODE), INSTANCE_ID = ?,
                            IS_BOOKED_FROM_UPLIFT = 1, IS_FAILED_THEN_BOOKED = 0, IS_MARKDOWN_CASE = 0,
                            RESPONSEORDERID = COALESCE(?, RESPONSEORDERID), LAST_MOD_TIME = ?
                        WHERE ID = ? AND BOOKING_STATUS = ?""")
                .params(bookingStatus, transactionStatus, supplierPaymentMode, instanceId, responseOrderId, now,
                        flightBookId, openStatus)
                .update();
    }

    public int updateBookStatusOnly(long flightBookId, int openStatus, int bookingStatus, Timestamp now) {
        return jdbc.sql("UPDATE TT_TS_FLIGHT_BOOK SET BOOKING_STATUS = ?, LAST_MOD_TIME = ? WHERE ID = ? AND BOOKING_STATUS = ?")
                .params(bookingStatus, now, flightBookId, openStatus).update();
    }

    public Integer findBookingStatus(long flightBookId) {
        return jdbc.sql("SELECT BOOKING_STATUS FROM TT_TS_FLIGHT_BOOK WHERE ID = ?").param(flightBookId)
                .query(Integer.class).optional().orElse(null);
    }

    public void updateSegmentTransaction(long flightBookId, String transactionId) {
        jdbc.sql("UPDATE TT_TS_FB_SEGMENT_DETAIL SET TRANSACTION_ID = ? WHERE ID = ?")
                .params(transactionId, flightBookId).update();
    }

    public void updateTicket(long flightBookId, TicketOutcome.Ticket ticket) {
        jdbc.sql("""
                        UPDATE TT_TS_FB_PAX_SEG_BOOK_DETAIL SET TICKET_NO = ?, TICKET_SUPPLIER_CARRIER_CODE = ?
                        WHERE ID = ? AND PASSENGER_NO = ?""")
                .params(ticket.number(), ticket.carrierCode(), flightBookId, ticket.passengerNo()).update();
    }

    /** Payment, invoice number (kept when the booking has one) and ticketing PCC of a booked flight. */
    public void updateInvoiceBooked(long flightBookId, String transactionId, String invoiceNumber, int credentialId) {
        jdbc.sql("""
                        UPDATE TT_TS_FB_INVOICE_DETAIL SET TRANSACTION_ID = ?, SUPPLIER_APPROVAL_CODE = '',
                            TICKETING_PCC_ID = CASE WHEN TICKETING_PCC_ID = 0 THEN ? ELSE TICKETING_PCC_ID END,
                            INVOICE_NUMBER = CASE WHEN COALESCE(INVOICE_NUMBER, '') = '' THEN ? ELSE INVOICE_NUMBER END
                        WHERE ID = ?""")
                .params(transactionId, credentialId, invoiceNumber, flightBookId).update();
    }

    /** {@code inQueue}: the order needs staff attention (failed or unknown); a booked order keeps its flag. */
    public void updateOrder(long orderPk, int bookingStatus, boolean inQueue, Timestamp paymentDueDate,
                            BigDecimal orderTotal) {
        jdbc.sql("""
                        UPDATE TT_TS_AGENT_ORDER SET AGENT_BOOKING_STATUS = ?, ORDER_STATUS = ?, PAYMENT_DUE_DATE = ?,
                            ORDER_TOTAL = ?, PLACED_IN_QUEUE = CASE WHEN ? THEN 1 ELSE PLACED_IN_QUEUE END
                        WHERE ID = ?""")
                .params(bookingStatus, bookingStatus, paymentDueDate, orderTotal, inQueue, orderPk).update();
    }

    public void placeInQueue(long orderPk) {
        jdbc.sql("UPDATE TT_TS_AGENT_ORDER SET PLACED_IN_QUEUE = 1 WHERE ID = ?").param(orderPk).update();
    }

    /** A held booking already has queue row 1, whose status legacy overwrote. */
    public void saveQueueHistory(long orderPk, String bookingRef, int bookingStatus, int createdBy, Timestamp now) {
        jdbc.sql("""
                        INSERT INTO TT_TS_BOOKING_QUEUE_HISTORY (ID, QUEUE_SEQ, BOOKING_REF_NO, AGENT_BOOKING_STATUS,
                            CREATION_TIME, CREATED_BY)
                        VALUES (?, 1, ?, ?, ?, ?)
                        ON DUPLICATE KEY UPDATE AGENT_BOOKING_STATUS = VALUES(AGENT_BOOKING_STATUS)""")
                .params(orderPk, bookingRef, bookingStatus, now, createdBy).update();
    }

    /** The booking's error row (one per booking, replaced by a later one). */
    public void saveError(long flightBookId, String bookingRef, String code, String message, Timestamp now) {
        jdbc.sql("""
                        INSERT INTO TT_TS_FB_ERROR_DETAILS (ID, FB_BOOKING_REF_NO, SEGMENT_REF_NO, ERROR_SEQUENCE,
                            BOOKING_ERROR_CODE, BOOKING_ERROR_MSG, LAST_MOD_TIME)
                        VALUES (?, ?, 1, 1, ?, ?, ?)
                        ON DUPLICATE KEY UPDATE BOOKING_ERROR_CODE = VALUES(BOOKING_ERROR_CODE),
                            BOOKING_ERROR_MSG = VALUES(BOOKING_ERROR_MSG), LAST_MOD_TIME = VALUES(LAST_MOD_TIME)""")
                .params(flightBookId, bookingRef, code, message, now).update();
    }

    /**
     * Takes a passenger's trip hash again after it was released while the customer was at the bank. Throws
     * {@link org.springframework.dao.DuplicateKeyException} on {@code UQ_TRIP_HASH}: booked meanwhile.
     */
    public void reserveTripHash(String bookingRef, int passengerNo, String tripHash) {
        jdbc.sql("UPDATE TT_TS_FB_PASSENGER_TRIP_HASH SET TRIP_HASH = ? WHERE FB_BOOKING_REF_NO = ? AND PASSENGER_NO = ?")
                .params(tripHash, bookingRef, passengerNo).update();
    }
}
