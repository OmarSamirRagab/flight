package com.odeysys.common.transferpnr.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * SQL of transfer PNR (legacy {@code TransferPnrDaoImpl} and the organization queries it uses). A PNR is matched on
 * {@code SP_PNR} or {@code AIRLINE_PNR} of a segment, the latest booking first, as legacy.
 */
@Repository
@RequiredArgsConstructor
public class TransferPnrRepository {

    public static final int PENDING = 0;
    public static final int ACCEPTED = 1;
    public static final int REJECTED = 2;
    public static final int CANCELLED = 3;

    private final JdbcClient jdbc;

    /** Legacy {@code PnrDetails}: the latest booking with this PNR. */
    public record PnrBooking(String bookingRef, String branchId, String agencyId, Integer bookingStatus,
                             String supplierName) {
    }

    /** Legacy {@code CHECK_PNR_EXISTS}. */
    public boolean pnrExists(String pnr) {
        return jdbc.sql("SELECT COUNT(*) FROM TT_TS_FB_SEGMENT_DETAIL WHERE SP_PNR = ? OR AIRLINE_PNR = ?")
                .params(pnr, pnr).query(Long.class).single() > 0;
    }

    /** Legacy {@code GET_PNR_DETAILS}. */
    public Optional<PnrBooking> findBooking(String pnr) {
        return jdbc.sql("""
                        SELECT b.FB_BOOKING_REF_NO, b.BRANCH_ID, b.AGENCY_ID, b.BOOKING_STATUS, b.SUPPLIER_NAME
                        FROM TT_TS_FLIGHT_BOOK b
                        JOIN TT_TS_FB_SEGMENT_DETAIL s ON b.FB_BOOKING_REF_NO = s.FB_BOOKING_REF_NO
                        WHERE s.SP_PNR = ? OR s.AIRLINE_PNR = ?
                        ORDER BY s.BOOKING_DATE DESC
                        LIMIT 1""")
                .params(pnr, pnr)
                .query((rs, i) -> new PnrBooking(rs.getString(1), rs.getString(2), rs.getString(3),
                        (Integer) rs.getObject(4), rs.getString(5)))
                .optional();
    }

    /** Legacy {@code CHECK_AGENCY_CODE_EXIST}. */
    public boolean agencyExists(String agencyCode) {
        return jdbc.sql("SELECT COUNT(*) FROM TT_ORGANIZATION WHERE ORGANIZATION_ID = ?")
                .param(agencyCode).query(Long.class).single() > 0;
    }

    /** The agency a pending request of this PNR is sent to, if any. */
    public Optional<String> findPendingTarget(String pnr) {
        return jdbc.sql("""
                        SELECT TO_AGENCY FROM TT_TS_TRANSFER_PNR_REQUEST
                        WHERE PNR = ? AND TRANSFER_PNR_REQUEST_STATUS = 0
                        ORDER BY ID DESC LIMIT 1""")
                .param(pnr).query(String.class).optional();
    }

    /** Legacy {@code GET_EXIST_PENDING_REQUEST_FOR_PNR}. */
    public boolean pendingExists(String pnr) {
        return jdbc.sql("""
                        SELECT COUNT(*) FROM TT_TS_TRANSFER_PNR_REQUEST
                        WHERE PNR = ? AND TRANSFER_PNR_REQUEST_STATUS = 0""")
                .param(pnr).query(Long.class).single() > 0;
    }

    /** Legacy {@code GET_REJECTED_REQUEST_COUNT_FOR_TARGET_AGENCY}. */
    public long countRejected(String pnr, String fromAgency, String toAgency) {
        return jdbc.sql("""
                        SELECT COUNT(*) FROM TT_TS_TRANSFER_PNR_REQUEST
                        WHERE PNR = ? AND FROM_AGENCY = ? AND TO_AGENCY = ? AND TRANSFER_PNR_REQUEST_STATUS = 2""")
                .params(pnr, fromAgency, toAgency).query(Long.class).single();
    }

    /** {@code TT_TS_SETTINGS.ACTION_VALUE} (legacy {@code SystemSettingService}, without its cache). */
    public Optional<String> setting(String key) {
        return jdbc.sql("SELECT ACTION_VALUE FROM TT_TS_SETTINGS WHERE ACTION_KEY = ? LIMIT 1")
                .param(key).query(String.class).optional();
    }

    /** Legacy {@code GET_COUNTRY_ID_BY_AGENCY_CODE}. */
    public Optional<Integer> countryOf(String agencyCode) {
        return jdbc.sql("SELECT COUNTRY_ID FROM TT_ORGANIZATION WHERE ORGANIZATION_ID = ? LIMIT 1")
                .param(agencyCode).query((rs, i) -> (Integer) rs.getObject(1)).optional();
    }

    /** Legacy {@code GET_TRANSFER_PNR_OPTION_WITH_ORGANIZATION_ID}. */
    public boolean transferOptionOn(String agencyCode) {
        return jdbc.sql("SELECT COUNT(*) FROM TT_ORGANIZATION WHERE ORGANIZATION_ID = ? AND TRANSFER_PNR = 1")
                .param(agencyCode).query(Long.class).single() > 0;
    }

    /**
     * Locks the booking row until the end of the transaction, so two requests about one booking are handled one after
     * the other. @return whether the booking exists
     */
    public boolean lockBooking(String bookingRef) {
        return !jdbc.sql("SELECT ID FROM TT_TS_FLIGHT_BOOK WHERE FB_BOOKING_REF_NO = ? FOR UPDATE")
                .param(bookingRef).query(Long.class).list().isEmpty();
    }

    /** Legacy {@code saveTransferPnrRequest}: a pending request; creation and modification times are the defaults. */
    public void insertPending(String bookingRef, String pnr, String fromAgency, String toAgency, int userId) {
        jdbc.sql("""
                        INSERT INTO TT_TS_TRANSFER_PNR_REQUEST (FB_BOOKING_REF_NO, PNR, FROM_AGENCY, TO_AGENCY,
                            TRANSFER_PNR_REQUEST_STATUS, CREATED_BY, LAST_UPDATED_BY)
                        VALUES (?, ?, ?, ?, 0, ?, ?)""")
                .params(bookingRef, pnr, fromAgency, toAgency, userId, userId).update();
    }

    /** A row of {@code TT_TS_TRANSFER_PNR_REQUEST}. */
    public record TransferRequest(int id, String bookingRef, String pnr, String fromAgency, String toAgency,
                                  int status, LocalDateTime creationTime) {
    }

    /** Legacy {@code GET_TRANSFER_PNR_REQUEST_BY_PNR} with the pending status. */
    public Optional<TransferRequest> findPending(String pnr) {
        return jdbc.sql("""
                        SELECT ID, FB_BOOKING_REF_NO, PNR, FROM_AGENCY, TO_AGENCY, TRANSFER_PNR_REQUEST_STATUS,
                               CREATION_TIME
                        FROM TT_TS_TRANSFER_PNR_REQUEST
                        WHERE PNR = ? AND TRANSFER_PNR_REQUEST_STATUS = 0
                        ORDER BY ID LIMIT 1""")
                .param(pnr)
                .query((rs, i) -> new TransferRequest(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getInt(6), rs.getTimestamp(7).toLocalDateTime()))
                .optional();
    }

    /** {@code TT_TS_FLIGHT_BOOK.ID} of a booking reference. */
    public Optional<Long> findBookId(String bookingRef) {
        return jdbc.sql("SELECT ID FROM TT_TS_FLIGHT_BOOK WHERE FB_BOOKING_REF_NO = ? LIMIT 1")
                .param(bookingRef).query(Long.class).optional();
    }

    /**
     * Ends a pending request (legacy {@code UPDATE_TRANSFER_PNR_STATUS_BY_PNR}, by its id). Only a pending request
     * changes, so of two concurrent calls one wins. @return rows changed
     */
    public int closePending(int requestId, int status, int userId) {
        return jdbc.sql("""
                        UPDATE TT_TS_TRANSFER_PNR_REQUEST SET TRANSFER_PNR_REQUEST_STATUS = ?, LAST_UPDATED_BY = ?
                        WHERE ID = ? AND TRANSFER_PNR_REQUEST_STATUS = 0""")
                .params(status, userId, requestId).update();
    }

    /** The pending request of a booking (the payment knows the booking, not the PNR). */
    public Optional<TransferRequest> findPendingByBookingRef(String bookingRef) {
        return jdbc.sql("""
                        SELECT ID, FB_BOOKING_REF_NO, PNR, FROM_AGENCY, TO_AGENCY, TRANSFER_PNR_REQUEST_STATUS,
                               CREATION_TIME
                        FROM TT_TS_TRANSFER_PNR_REQUEST
                        WHERE FB_BOOKING_REF_NO = ? AND TRANSFER_PNR_REQUEST_STATUS = 0
                        ORDER BY ID LIMIT 1""")
                .param(bookingRef)
                .query((rs, i) -> new TransferRequest(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getInt(6), rs.getTimestamp(7).toLocalDateTime()))
                .optional();
    }

    /** The agency taking a transferred booking over. */
    public record NewOwner(String agencyCode, String branchCode, int userId, String email, String currency) {
    }

    /**
     * Legacy {@code updateTicketWithTargetAgency}: the booking, its order and their rows become the new agency's, while
     * the booking is still on hold. Amounts are not converted: both agencies use the booking's currency (checked
     * before). @return rows of the booking changed (1, or 0 when it left the hold)
     */
    public int moveOwnership(long flightBookId, long orderPk, NewOwner owner, Timestamp now) {
        int moved = jdbc.sql("""
                        UPDATE TT_TS_FLIGHT_BOOK SET AGENCY_ID = ?, BRANCH_ID = ?, CREATED_BY = ?, LAST_UPDATED_BY = ?,
                            LAST_MOD_TIME = ?
                        WHERE ID = ? AND BOOKING_STATUS = 3""")
                .params(owner.agencyCode(), owner.branchCode(), owner.userId(), owner.userId(), now, flightBookId)
                .update();
        if (moved != 1) {
            return moved;
        }
        jdbc.sql("UPDATE TT_TS_FB_INVOICE_DETAIL SET CREATED_BY = ? WHERE ID = ?")
                .params(owner.userId(), flightBookId).update();
        jdbc.sql("UPDATE TT_TS_FB_SEGMENT_DETAIL SET BOOKER_ID = ? WHERE ID = ?")
                .params(owner.userId(), flightBookId).update();
        jdbc.sql("UPDATE TT_TS_FB_PASSENGER_DETAIL SET EMAIL_ID = ? WHERE ID = ?")
                .params(owner.email(), flightBookId).update();
        jdbc.sql("""
                        UPDATE TT_TS_AGENT_ORDER SET AGENCY_ID = ?, BRANCH_ID = ?, ORDER_CURRENCY = ?, CREATED_BY = ?,
                            LAST_UPDATED_BY = ?, LAST_MOD_TIME = ?
                        WHERE ID = ?""")
                .params(owner.agencyCode(), owner.branchCode(), owner.currency(), owner.userId(), owner.userId(), now,
                        orderPk)
                .update();
        jdbc.sql("UPDATE TT_TS_AGENT_ORDER_PRODUCT_REF SET CREATED_BY = ? WHERE ID = ?")
                .params(owner.userId(), orderPk).update();
        return moved;
    }
}
