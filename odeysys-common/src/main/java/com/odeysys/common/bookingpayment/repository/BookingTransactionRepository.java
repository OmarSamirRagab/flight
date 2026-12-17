package com.odeysys.common.bookingpayment.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.Optional;

/** SQL of a booking payment: {@code TT_TS_TRANSACTION}, its details and the bank's answers. */
@Repository
@RequiredArgsConstructor
public class BookingTransactionRepository {

    private final JdbcClient jdbc;

    /** A transaction row, legacy {@code processDBDetailsPGTransaction} for a flight. */
    public record NewTransaction(String orderId, String transactionId, int paymentMode, int gatewayId, int userId,
                                 BigDecimal bookingAmount, BigDecimal gatewayAmount, BigDecimal surcharge,
                                 BigDecimal surchargePercent, BigDecimal total, BigDecimal adjustment, String currency,
                                 int paymentStatus, Integer bankStatus, String sessionId, int customerFop,
                                 int batchNumber, Timestamp now) {
    }

    /** A started booking payment of the agency. */
    public record StoredTransaction(long pk, String transactionId, String orderId, String bookingRef, int gatewayId,
                                    int paymentStatus, String bankSessionId, String successIndicator) {
    }

    /** Returns the generated {@code ID}. */
    public long insert(NewTransaction t) {
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO TT_TS_TRANSACTION
                            (ORDER_ID, TRANSACTION_ID, PAYMENT_MODE, PAYMENT_GATEWAY_ID, PRODUCT_TYPE, STATUS, USER_ID,
                             BOOKING_AMOUNT, PG_PAYMENT_AMOUNT, PG_SERVICE_CHARGE, PG_SERVICE_CHARGE_PERCENT,
                             TOTAL_AMOUNT, ADJUSTMENT_AMOUNT, PAYMENT_CURRENCY, CURRENT_PAYMENT_STATUS,
                             CURRENT_REFUND_STATUS, PAYMENT_RESPONSE_CODE, PAYMENT_RESPONSE_DESC, RECONCILE_WITH_PG,
                             PG_PAYMENT_STATUS, SETTELEMENT_ID, SETTLEMENT_TYPE, TRANS_TOKEN, JSESSION_ID,
                             REQUEST_ORIGIN, DOC_REFERENCE_NO, TRANSACTION_REMARK, BOOKER_ID, CREATION_TIME,
                             LAST_MOD_TIME, CREATED_BY, LAST_UPDATED_BY, FOP_SUPPLIER, FOP_CUSTOMER,
                             WALLET_PAYMENT_TYPE, CROSSSELLING_DISCOUNT, FOP_SUPPLIER2, CUSTOMER_AMOUNT, BATCH_NUMBER)
                        VALUES (?, ?, ?, ?, 0, 0, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, '', '', 0, ?, '', 0, '', ?, 0, '', '',
                                ?, ?, ?, ?, ?, 0, ?, 0, 0, 0, 0, ?)""")
                .params(t.orderId(), t.transactionId(), t.paymentMode(), t.gatewayId(), t.userId(), t.bookingAmount(),
                        t.gatewayAmount(), t.surcharge(), t.surchargePercent(), t.total(), t.adjustment(),
                        t.currency(), t.paymentStatus(), t.bankStatus(), t.sessionId(), t.userId(), t.now(), t.now(),
                        t.userId(), t.userId(), t.customerFop(), t.batchNumber())
                .update(key, "ID");
        Number id = key.getKey();
        if (id == null) {
            throw new IllegalStateException("No generated ID for TT_TS_TRANSACTION");
        }
        return id.longValue();
    }

    public void insertDetails(long transactionPk, String bookingRef, int customerFop, int userId, Timestamp now) {
        jdbc.sql("""
                        INSERT INTO TT_TS_TRANSACTION_DETAILS
                            (ID, PRODUCT_BOOKING_REF, CURRENT_BOOKING_STATUS, CURRENT_REFUND_STATUS, LAST_MOD_TIME,
                             LAST_UPDATED_BY, FOP_SUPPLIER, FOP_CUSTOMER, FOP_SUPPLIER2)
                        VALUES (?, ?, 0, 0, ?, ?, 0, ?, 0)""")
                .params(transactionPk, bookingRef, now, userId, customerFop).update();
    }

    /** {@code TAB_SEQUENCE_MANAGER} BatchNumber; 0 when missing or not a number. */
    public int findBatchNumber() {
        return jdbc.sql("SELECT COALESCE(SEQ_VALUE, 0) FROM TAB_SEQUENCE_MANAGER WHERE SEQ_NAME = 'BatchNumber' LIMIT 1")
                .query(String.class).optional().filter(v -> v.trim().matches("\\d{1,9}"))
                .map(v -> Integer.parseInt(v.trim())).orElse(0);
    }

    /**
     * Moves the payment to a new status only from the expected one; false when another request got there first. This is
     * what makes a wallet debit and a bank confirmation run once.
     */
    public boolean moveStatus(long transactionPk, int expected, int next) {
        return jdbc.sql("UPDATE TT_TS_TRANSACTION SET CURRENT_PAYMENT_STATUS = ? WHERE ID = ? AND CURRENT_PAYMENT_STATUS = ?")
                .params(next, transactionPk, expected).update() == 1;
    }

    /** {@code WALLET_MODE}: 0 paid from the top-up balance, 1 from the credit limit. */
    public void updateWalletMode(long transactionPk, int walletMode) {
        jdbc.sql("UPDATE TT_TS_TRANSACTION SET WALLET_MODE = ? WHERE ID = ?").params(walletMode, transactionPk).update();
    }

    /** Booking status of the payment's details and the supplier form of payment (1 cash), as legacy after the booking. */
    public void updateBookingStatus(long transactionPk, int bookingStatus) {
        jdbc.sql("UPDATE TT_TS_TRANSACTION_DETAILS SET CURRENT_BOOKING_STATUS = ? WHERE ID = ?")
                .params(bookingStatus, transactionPk).update();
        jdbc.sql("UPDATE TT_TS_TRANSACTION SET FOP_SUPPLIER = 1 WHERE ID = ?").param(transactionPk).update();
    }

    /** Raises {@code PG_PAYMENT_STATUS}, never lowers it (legacy {@code UPDATE_PG_PAYMENT_STATUS}). */
    public void raiseBankStatus(long transactionPk, int status) {
        jdbc.sql("""
                        UPDATE TT_TS_TRANSACTION SET PG_PAYMENT_STATUS = ?
                        WHERE ID = ? AND PG_PAYMENT_STATUS IS NOT NULL AND PG_PAYMENT_STATUS < ?""")
                .params(status, transactionPk, status).update();
    }

    public void storeBankSession(long transactionPk, String sessionId, String successIndicator) {
        jdbc.sql("UPDATE TT_TS_TRANSACTION SET SETTELEMENT_ID = ?, TRANS_TOKEN = ? WHERE ID = ?")
                .params(sessionId, successIndicator, transactionPk).update();
    }

    /** What the bank answered to the capture or the release; null keeps the stored value. */
    public void storeBankResult(long transactionPk, String description, String authorizationCode, String receipt) {
        jdbc.sql("""
                        UPDATE TT_TS_TRANSACTION SET PAYMENT_RESPONSE_DESC = COALESCE(?, PAYMENT_RESPONSE_DESC),
                            PAYMENT_XID = COALESCE(?, PAYMENT_XID), DOC_REFERENCE_NO = COALESCE(?, DOC_REFERENCE_NO)
                        WHERE ID = ?""")
                .params(description, authorizationCode, receipt, transactionPk).update();
    }

    /** One row per bank call (legacy {@code TT_TS_TRANSACTION_RESPONSES}). */
    public void insertBankCall(String transactionId, int sequence, String requestType, String response, Timestamp now) {
        jdbc.sql("""
                        INSERT INTO TT_TS_TRANSACTION_RESPONSES
                            (TRANSACTION_ID, CALL_SEQUENE, TRANSACTION_REQUEST_TYPE, CREATION_TIME, TRANSACTION_RESPONSE_DESC)
                        VALUES (?, ?, ?, ?, ?)""")
                .params(transactionId, sequence, requestType, now, response).update();
    }

    /** A flight booking payment, only when the order belongs to the organization and this user started it. */
    public Optional<StoredTransaction> find(String transactionId, String organization, int userId) {
        return jdbc.sql("""
                        SELECT t.ID, t.TRANSACTION_ID, t.ORDER_ID, d.PRODUCT_BOOKING_REF, t.PAYMENT_GATEWAY_ID,
                               t.CURRENT_PAYMENT_STATUS, t.SETTELEMENT_ID, t.TRANS_TOKEN
                        FROM TT_TS_TRANSACTION t
                        JOIN TT_TS_AGENT_ORDER o ON o.ORDER_ID = t.ORDER_ID
                        JOIN TT_TS_TRANSACTION_DETAILS d ON d.ID = t.ID
                        WHERE t.TRANSACTION_ID = ? AND t.PRODUCT_TYPE = 0 AND t.USER_ID = ? AND o.AGENCY_ID = ?""")
                .params(transactionId, userId, organization)
                .query((rs, i) -> new StoredTransaction(rs.getLong(1), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getInt(5), rs.getInt(6), rs.getString(7), rs.getString(8)))
                .list().stream().findFirst();
    }
}
