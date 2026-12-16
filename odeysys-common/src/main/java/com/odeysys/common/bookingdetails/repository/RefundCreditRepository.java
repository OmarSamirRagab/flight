package com.odeysys.common.bookingdetails.repository;

import com.odeysys.common.bookingdetails.model.RefundAmounts.Share;
import com.odeysys.common.bookingdetails.model.WalletBalances;
import com.odeysys.common.bookingdetails.model.WalletRefund;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The refund record ({@code REFUND_DETAILS}, its history and passengers) and the wallet credit of a void or refund.
 * Every method belongs to one transaction of {@code RefundCreditService}.
 */
@Repository
@RequiredArgsConstructor
public class RefundCreditRepository {

    private static final int REFUNDED = 2;
    /** {@code CANCELLATION_DETAILS.REFUND_MODE}: without an admin's manual refund. */
    private static final int AUTOMATIC = 1;
    private static final int AGENCY_USER = 3;

    private final JdbcClient jdbc;

    /** The booking's refund record; a booking has one. */
    public record RefundRecord(int seqNo, String refundId, BigDecimal refundAmount, BigDecimal cancellationAmount) {}

    /** The booking status, the row locked until the transaction ends. */
    public Optional<Integer> lockBooking(int flightId) {
        return jdbc.sql("SELECT BOOKING_STATUS FROM TT_TS_FLIGHT_BOOK WHERE ID = ? FOR UPDATE").param(flightId)
                .query(Integer.class).optional();
    }

    /** Whether each passenger's tickets are all cancelled. */
    public Map<Integer, Boolean> cancelledPassengers(int flightId) {
        Map<Integer, Boolean> cancelled = new HashMap<>();
        jdbc.sql("SELECT PASSENGER_NO, MIN(CASE WHEN TICKET_BOOKING_STATUS = 8 THEN 1 ELSE 0 END) "
                        + "FROM TT_TS_FB_PAX_SEG_BOOK_DETAIL WHERE ID = ? GROUP BY PASSENGER_NO").param(flightId)
                .query(rs -> {
                    cancelled.put(rs.getInt(1), rs.getInt(2) == 1);
                });
        return cancelled;
    }

    /** What the passengers were sold for: their fares on every journey and their extras (a bundle counts once). */
    public BigDecimal saleAmount(int flightId, Collection<Integer> passengerNos) {
        return jdbc.sql("""
                        SELECT (SELECT COALESCE(SUM(PAX_ODEYSYS_FARE), 0) FROM TT_TS_FB_PAX_SEG_BOOK_DETAIL
                                WHERE ID = :id AND PASSENGER_NO IN (:passengers))
                             + (SELECT COALESCE(SUM(SSR_AMOUNT), 0) FROM TT_TS_FB_PASSENGER_SSR
                                WHERE ID = :id AND PASSENGER_NO IN (:passengers) AND (SSR_TYPE <> 3 OR LEG_NO = 1))""")
                .param("id", flightId).param("passengers", passengerNos)
                .query(BigDecimal.class).single();
    }

    // ---------------------------------------------------------------- refund record

    public Optional<RefundRecord> lockRefund(String bookingRef) {
        return jdbc.sql("SELECT SEQ_NO, REFUND_ID, COALESCE(REFUND_AMOUNT, 0), COALESCE(TOTAL_CANCELLATION_AMOUNT, 0) "
                        + "FROM REFUND_DETAILS WHERE BOOKING_REF_NO = ? FOR UPDATE").param(bookingRef)
                .query((rs, i) -> new RefundRecord(rs.getInt(1), rs.getString(2), rs.getBigDecimal(3),
                        rs.getBigDecimal(4)))
                .optional();
    }

    public Set<Integer> refundedPassengers(int refundSeqNo) {
        return new HashSet<>(jdbc.sql("SELECT PASSENGER_NO FROM CANCELLATION_DETAILS WHERE SEQ_NO = ?")
                .param(refundSeqNo).query(Integer.class).list());
    }

    public int insertRefund(String refundId, String bookingRef, int status, BigDecimal amount, BigDecimal charge,
                            String transactionId, boolean partial, int userId, Timestamp now) {
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO REFUND_DETAILS (REFUND_ID, REFUND_STATUS, BOOKING_REF_NO, REFUND_AMOUNT,
                            TOTAL_CANCELLATION_AMOUNT, TOTAL_REFUND_AMOUNT, CREATION_TIME, LAST_MOD_TIME, TRANSACTION_ID,
                            IS_PARTIAL_REFUND, UPDATED_BY)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(refundId, status, bookingRef, amount, charge, net(amount, charge), now, now, transactionId,
                        partial ? "Y" : "N", userId)
                .update(key, "SEQ_NO");
        Number seqNo = key.getKey();
        if (seqNo == null) {
            throw new IllegalStateException("No generated key");
        }
        return seqNo.intValue();
    }

    /** The totals now include this refund. */
    public void updateRefund(int seqNo, int status, BigDecimal amount, BigDecimal charge, boolean partial, int userId,
                             Timestamp now) {
        jdbc.sql("""
                        UPDATE REFUND_DETAILS SET REFUND_STATUS = ?, REFUND_AMOUNT = ?, TOTAL_CANCELLATION_AMOUNT = ?,
                            TOTAL_REFUND_AMOUNT = ?, LAST_MOD_TIME = ?, IS_PARTIAL_REFUND = ?, UPDATED_BY = ?
                        WHERE SEQ_NO = ?""")
                .params(status, amount, charge, net(amount, charge), now, partial ? "Y" : "N", userId, seqNo).update();
    }

    /** Legacy puts the whole amount on the first passenger of the refund; the others get 0. */
    public void insertRefundedPassenger(int seqNo, String refundId, Share passenger, BigDecimal amount,
                                        BigDecimal charge, String creditNoteNo, int userId, Timestamp now) {
        jdbc.sql("""
                        INSERT INTO CANCELLATION_DETAILS (SEQ_NO, REFUND_ID, REFUND_STATUS, CANCELLATION_CHARGES,
                            REFUND_AMOUNT, TOTAL_REFUND_AMOUNT, CREATION_TIME, CREDIT_NOTE_NO, CREATED_BY, LAST_MOD_TIME,
                            UPDATED_BY, PASSENGER_NO, PASSENGER_TYPE, REFUND_MODE)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(seqNo, refundId, REFUNDED, charge, amount, net(amount, charge), now, creditNoteNo, userId, now,
                        userId, passenger.passengerNo(), passenger.passengerType(), AUTOMATIC)
                .update();
    }

    public void insertRefundHistory(String parentRefundId, String historyId, BigDecimal amount, int userId,
                                    Timestamp now) {
        jdbc.sql("INSERT INTO REFUND_DETAILS_HISTORY (PARENT_REFUND_ID, REFUND_ID, REFUND_AMOUNT, CREATION_TIME, "
                        + "LAST_MOD_TIME, UPDATED_BY) VALUES (?, ?, ?, ?, ?, ?)")
                .params(parentRefundId, historyId, amount, now, now, userId).update();
    }

    private static BigDecimal net(BigDecimal amount, BigDecimal charge) {
        return amount.subtract(charge).max(BigDecimal.ZERO);
    }

    // ---------------------------------------------------------------- wallet

    /** The agency's wallet, locked until the transaction ends. */
    public Optional<WalletBalances> lockWallet(String organization) {
        return jdbc.sql("""
                        SELECT COALESCE(WALLET_AMOUNT, 0), COALESCE(TOPUP_BALANCE, 0), COALESCE(CREDIT_LIMIT_BALANCE, 0),
                               COALESCE(CREDIT_LIMIT, 0), COALESCE(ODEYSYS_OS, 0), COALESCE(ODEYSYS_OS_THRESHOLD, 0)
                        FROM TT_ORG_FIN_DETAIL WHERE ORGANIZATION_ID = ? FOR UPDATE""")
                .param(organization)
                .query((rs, i) -> new WalletBalances(rs.getBigDecimal(1), rs.getBigDecimal(2), rs.getBigDecimal(3),
                        rs.getBigDecimal(4), rs.getBigDecimal(5), rs.getBigDecimal(6)))
                .optional();
    }

    /** Relative, like every legacy wallet update; {@code LAST_MOD_TIME} is a text column. */
    public int creditWallet(String organization, WalletRefund change, int userId, String transactionId, String now) {
        return jdbc.sql("""
                        UPDATE TT_ORG_FIN_DETAIL SET WALLET_AMOUNT = COALESCE(WALLET_AMOUNT, 0) + ?,
                            TOPUP_BALANCE = COALESCE(TOPUP_BALANCE, 0) + ?,
                            CREDIT_LIMIT_BALANCE = COALESCE(CREDIT_LIMIT_BALANCE, 0) + ?,
                            ODEYSYS_OS = COALESCE(ODEYSYS_OS, 0) - ?,
                            IS_BLOCKED = CASE WHEN ? = 1 THEN 0 ELSE IS_BLOCKED END,
                            LAST_UPDATED_BY = ?, LAST_MOD_TIME = ?, LAST_TRANSACTION_ID = ?, LAST_TRANSACTION_TYPE = 1
                        WHERE ORGANIZATION_ID = ?""")
                .params(change.wallet(), change.topUp(), change.creditBalance(), change.outstandingPaid(),
                        change.unblocks() ? 1 : 0, userId, now, transactionId, organization)
                .update();
    }

    public int lockLastAuditSequence(String organization) {
        return jdbc.sql("""
                        SELECT TXN_SEQ FROM TT_ORG_WALLET_TRANSACTION_AUDIT WHERE ORGANIZATION_ID = ?
                        ORDER BY TXN_SEQ DESC LIMIT 1 FOR UPDATE""")
                .param(organization).query(Integer.class).optional().orElse(0);
    }

    /** @param entry 0 for the balances before the credit, 1 for those after it */
    public void insertWalletAudit(String organization, int sequence, int entry, BigDecimal amount, String currency,
                                  WalletBalances balances, String transactionId, int userId, Timestamp now) {
        jdbc.sql("""
                        INSERT INTO TT_ORG_WALLET_TRANSACTION_AUDIT
                            (ORGANIZATION_ID, TXN_SEQ, PAYMENT_MODE, TXN_DATE_TME, TXN_MODE, TRANSACTION_AMOUNT,
                             TRANSACTION_TYPE, CURRENCY, CREDIT_LIMIT, WALLET_BALANCE, TOPUP_BALANCE,
                             CREDIT_LIMIT_BALANCE, TRANSACTION_ID, TXN_DONE_BY_USER_TYPE, TXN_DONE_BY, LAST_MOD_TIME,
                             LAST_MODIFIED_BY, PRODUCT_NAME, ENTRY_COUNT)
                        VALUES (?, ?, 2, ?, 2, ?, 4, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'Flight', ?)""")
                .params(organization, sequence, now, amount, currency, balances.creditLimit(), balances.wallet(),
                        balances.topUp(), balances.creditBalance(), transactionId, AGENCY_USER, userId, now, userId,
                        entry)
                .update();
    }

    public void insertSettlement(String organization, String reference, BigDecimal amount, WalletRefund change,
                                 Timestamp now) {
        jdbc.sql("INSERT INTO SETTLEMENT_DETAILS (REF_NO, AGENCY_CODE, TOTAL_AMOUNT, SETTLEMENT_AMOUNT, TOPUP_AMOUNT, "
                        + "CREATION_TIME, LAST_MOD_TIME, SETTLEMENT_TYPE) VALUES (?, ?, ?, ?, ?, ?, ?, 1)")
                .params(reference, organization, amount, change.settled(), change.settledToTopUp(), now, now).update();
    }
}
