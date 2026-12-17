package com.odeysys.common.bookingdetails.repository;

import com.odeysys.common.bookingdetails.model.ChargeRule;
import com.odeysys.common.bookingdetails.model.RefundAction;
import com.odeysys.common.bookingdetails.model.RefundBooking.Money;
import com.odeysys.common.bookingdetails.model.RefundBooking.Ticket;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * What a void and an online refund read of a booking beyond {@link BookingDetailsRepository}, and the cancellation of
 * its tickets on our side.
 */
@Repository
@RequiredArgsConstructor
public class RefundBookingRepository {

    private static final int CANCELLED = 8;

    private final JdbcClient jdbc;

    /** The booking of {@code TT_TS_FLIGHT_BOOK.ID}. */
    public record Header(int flightId, String bookingRef, String orderId, String agencyId, Money money) {}

    public Optional<Header> header(int flightId) {
        return jdbc.sql("""
                        SELECT F.ID, F.FB_BOOKING_REF_NO, F.ORDER_ID, F.AGENCY_ID, F.TOTAL_FLIGHT_FARE,
                               F.TOTAL_ODEYSYS_DISCOUNT, F.CURR_EXCHANGE_RATE,
                               COALESCE(N.NDC_RESPONSE_ID, F.ResponseOrderID)
                        FROM TT_TS_FLIGHT_BOOK F LEFT JOIN TT_TS_FB_NDC_RESPONSE N ON N.FLIGHT_BOOK_ID = F.ID
                        WHERE F.ID = ? LIMIT 1""")
                .param(flightId)
                .query((rs, i) -> new Header(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        new Money(rs.getBigDecimal(5), rs.getBigDecimal(6), rs.getBigDecimal(7), rs.getString(8))))
                .optional();
    }

    public List<Ticket> tickets(int flightId) {
        return jdbc.sql("""
                        SELECT SEGMENT_REF_NO, PASSENGER_NO, TICKET_NO, TICKET_SUPPLIER_CARRIER_CODE,
                               TICKET_BOOKING_STATUS, PAX_FLIGHT_FARE, PAX_ODEYSYS_DISCOUNT, PAX_ODEYSYS_FARE
                        FROM TT_TS_FB_PAX_SEG_BOOK_DETAIL WHERE ID = ? ORDER BY SEGMENT_REF_NO, PASSENGER_NO""")
                .param(flightId)
                .query((rs, i) -> new Ticket(rs.getInt(1), rs.getInt(2), rs.getString(3), rs.getString(4),
                        rs.getInt(5), rs.getBigDecimal(6), rs.getBigDecimal(7), rs.getBigDecimal(8)))
                .list();
    }

    /** Legacy {@code FETCH_CANCELLATION_CHARGE_RULE_BY_COUNTRY} / {@code FETCH_VOID_CHARGE_RULE_BY_COUNTRY}. */
    public Optional<ChargeRule> chargeRule(int countryId, RefundAction action) {
        return jdbc.sql("""
                        SELECT LEIVED_BY, MARKUP_VALUE, MARKUP_VALUE_CHILD, MARKUP_VALUE_INFANT FROM TT_TS_RULES
                        WHERE RULE_TYPE = 3 AND RULE_SUB_TYPE = ? AND STATUS = 1 AND APPROVAL_STATUS = 1
                          AND FIND_IN_SET(?, COUNTRY) > 0
                        ORDER BY RULES_UID LIMIT 1""")
                .params(action.code(), String.valueOf(countryId))
                .query((rs, i) -> new ChargeRule(rs.getObject(1) == null ? null : rs.getInt(1), rs.getBigDecimal(2),
                        rs.getBigDecimal(3), rs.getBigDecimal(4)))
                .optional();
    }

    // ---------------------------------------------------------------- cancellation on our side

    public void cancelTicket(int flightId, int segmentRefNo, int passengerNo) {
        jdbc.sql("""
                        UPDATE TT_TS_FB_PAX_SEG_BOOK_DETAIL SET TICKET_BOOKING_STATUS = ?
                        WHERE ID = ? AND SEGMENT_REF_NO = ? AND PASSENGER_NO = ?""")
                .params(CANCELLED, flightId, segmentRefNo, passengerNo).update();
    }

    public void cancelExtras(int flightId, Collection<Integer> passengerNos) {
        jdbc.sql("UPDATE TT_TS_FB_PASSENGER_SSR SET BOOKING_STATUS = :status WHERE ID = :id "
                        + "AND PASSENGER_NO IN (:passengers)")
                .param("status", CANCELLED).param("id", flightId).param("passengers", passengerNos).update();
    }

    public boolean hasActiveTicket(int flightId) {
        return jdbc.sql("SELECT COUNT(*) FROM TT_TS_FB_PAX_SEG_BOOK_DETAIL WHERE ID = ? "
                        + "AND COALESCE(TICKET_BOOKING_STATUS, 0) <> ?")
                .params(flightId, CANCELLED).query(Integer.class).single() > 0;
    }

    public int updateBookingStatus(int flightId, int status, int userId, Timestamp now) {
        return jdbc.sql("UPDATE TT_TS_FLIGHT_BOOK SET BOOKING_STATUS = ?, LAST_UPDATED_BY = ?, LAST_MOD_TIME = ? "
                + "WHERE ID = ?").params(status, userId, now, flightId).update();
    }

    public void updateSegmentStatus(int flightId, int status) {
        jdbc.sql("UPDATE TT_TS_FB_SEGMENT_DETAIL SET BOOKING_STATUS = ? WHERE ID = ?").params(status, flightId)
                .update();
    }

    /** The order's and its booking's agent status, as the legacy cancellation left them. */
    public void updateOrderStatus(int orderContentId, String bookingRef, int orderStatus, int bookingStatus,
                                  int userId, Timestamp now) {
        jdbc.sql("UPDATE TT_TS_AGENT_ORDER SET ORDER_STATUS = ?, AGENT_BOOKING_STATUS = ? WHERE ID = ?")
                .params(orderStatus, orderStatus, orderContentId).update();
        jdbc.sql("""
                        UPDATE TT_TS_AGENT_ORDER_PRODUCT_REF SET AGENT_BOOKING_STATUS = ?, LAST_MOD_TIME = ?,
                            LAST_UPDATED_BY = ?
                        WHERE ID = ? AND BOOKING_REF_NO = ?""")
                .params(bookingStatus, now, userId, orderContentId, bookingRef).update();
    }

    /** Open cancellation (10) and amendment (13) requests of the booking are done (status 4). */
    public void closeCancellationNotes(int orderContentId, String bookingRef) {
        jdbc.sql("UPDATE TT_TS_AGENT_ORDER_LOG_NOTES SET STATUS = 4 WHERE ID = ? AND BOOKING_REFERENCE_NO = ? "
                + "AND OPERATION_TYPE IN (10, 13)").params(orderContentId, bookingRef).update();
    }

    // ---------------------------------------------------------------- voided status

    /** The booking was voided, not just cancelled; {@link #markBookingVoided} reads it once the void is credited. */
    public void setVoidFlag(String bookingRef) {
        jdbc.sql("UPDATE TT_TS_FLIGHT_BOOK SET IS_VOID_BY_ADMIN = 1 WHERE FB_BOOKING_REF_NO = ?").param(bookingRef)
                .update();
    }

    /** Legacy {@code MARK_BOOKING_VOIDED}: not when the booking also has an online refund request. */
    public void markBookingVoided(String bookingRef) {
        jdbc.sql("""
                        UPDATE TT_TS_FLIGHT_BOOK SET BOOKING_STATUS = CASE WHEN BOOKING_STATUS = 8 THEN 12 ELSE 30 END
                        WHERE FB_BOOKING_REF_NO = :ref AND BOOKING_STATUS IN (8, 9, 30) AND IS_VOID_BY_ADMIN = 1
                          AND NOT EXISTS (SELECT 1 FROM AUTOMATIC_REFUND_REQUESTS R
                                          WHERE R.FB_BOOKING_REF_NO = :ref AND R.ACTION_TYPE = 0)""")
                .param("ref", bookingRef).update();
    }

    /** Legacy {@code MARK_ORDER_VOIDED}: the order line follows a voided (12) or partially voided (30) booking. */
    public void markOrderVoided(String bookingRef, int userId, Timestamp now) {
        jdbc.sql("""
                        UPDATE TT_TS_AGENT_ORDER_PRODUCT_REF SET AGENT_BOOKING_STATUS =
                            (SELECT CASE WHEN MIN(F.BOOKING_STATUS) = 12 THEN 8 ELSE 30 END FROM TT_TS_FLIGHT_BOOK F
                             WHERE F.FB_BOOKING_REF_NO = :ref), LAST_MOD_TIME = :now, LAST_UPDATED_BY = :user
                        WHERE BOOKING_REF_NO = :ref AND AGENT_BOOKING_STATUS IN (9, 16, 30)
                          AND EXISTS (SELECT 1 FROM TT_TS_FLIGHT_BOOK F WHERE F.FB_BOOKING_REF_NO = :ref
                                      AND F.BOOKING_STATUS IN (12, 30) AND F.IS_VOID_BY_ADMIN = 1)""")
                .param("ref", bookingRef).param("now", now).param("user", userId).update();
    }
}
