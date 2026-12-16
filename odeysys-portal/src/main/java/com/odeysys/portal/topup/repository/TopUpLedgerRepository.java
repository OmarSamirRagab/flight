package com.odeysys.portal.topup.repository;

import com.odeysys.portal.topup.model.StoredTopUp;
import com.odeysys.portal.topup.model.TopUp;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.Optional;

/**
 * SQL of the wallet top-up ledger, in the legacy layout: agent order + product ref, {@code TT_TS_AGENCY_TOPUP} +
 * invoice, {@code TT_TS_TRANSACTION} + details and responses, the wallet audit entry and the advance-credit row.
 */
@Repository
@RequiredArgsConstructor
public class TopUpLedgerRepository {

    private final JdbcClient jdbc;

    /** Agency balances for the wallet audit entry. */
    public record Balances(double wallet, double topUp, double creditBalance, double creditLimit) {
    }

    // ---------------------------------------------------------------- start

    /** Returns the generated order ID. */
    public long insertOrder(String orderId, String agencyCode, String branchCode, int orderType, double amount,
                            String currency, Timestamp now, Integer userId) {
        KeyHolder orderKey = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO TT_TS_AGENT_ORDER
                            (ORDER_ID, AGENCY_ID, BRANCH_ID, ORDER_TYPE, ORDER_STATUS, ORDER_TOTAL, ORDER_CURRENCY,
                             CREATION_TIME, CREATED_BY, LAST_UPDATED_BY, LAST_MOD_TIME, AGENT_BOOKING_STATUS, PLACED_IN_QUEUE,
                             ODEYSYS_BOOKING_STATUS, LOCKED_STATUS, LAST_LOCK_ACQUIRED_BY, AGENT_OR_MANAGER_ID)
                        VALUES (?, ?, ?, ?, 0, ?, ?, ?, ?, ?, ?, 0, 0, 0, 0, 0, 0)""")
                .params(orderId, agencyCode, branchCode, orderType, amount, currency, now, userId, userId, now)
                .update(orderKey, "ID");
        return key(orderKey);
    }

    public void insertOrderProductRef(long orderPk, int orderType, Timestamp now, Integer userId) {
        jdbc.sql("""
                        INSERT INTO TT_TS_AGENT_ORDER_PRODUCT_REF
                            (ID, SEQUENCE, ORDER_TYPE, PRODUCT_TYPE, BOOKED_FROM, CREATION_TIME, CREATED_BY,
                             AGENT_BOOKING_STATUS, TTHREE_BOOKING_STATUS)
                        VALUES (?, 1, ?, ?, 0, ?, ?, 0, 0)""")
                .params(orderPk, orderType, orderType, now, userId)
                .update();
    }

    /** Returns the generated top-up ID. */
    public long insertTopUp(String tpRefNo, String orderId, String agencyCode, String branchId, String agentId,
                            String currency, double amount, Timestamp now, String remarks, String receiptNo) {
        KeyHolder topUpKey = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO TT_TS_AGENCY_TOPUP
                            (TP_REF_NO, ORDER_ID, AGENCY_ID, BRANCH_ID, AGENT_ID, CURRENCY_CODE, AMOUNT, STATUS,
                             TRANSACTION_STATUS, CREATION_TIME, LAST_MOD_TIME, CREATED_BY, LAST_UPDATED_BY,
                             TOP_UP_REMARK, RECIEPT_NUMBER)
                        VALUES (?, ?, ?, ?, ?, ?, ?, '0', '0', ?, ?, 0, 0, ?, ?)""")
                .params(tpRefNo, orderId, agencyCode, branchId, agentId, currency, amount, now, now, remarks, receiptNo)
                .update(topUpKey, "ID");
        return key(topUpKey);
    }

    public void insertTopUpInvoice(long topUpId, String tpRefNo, double amount, String currency, Timestamp now) {
        jdbc.sql("""
                        INSERT INTO TT_TS_AGENCY_TOPUP_INVOICE
                            (ID, TP_REF_NO, TOPUP_AMOUNT, TXN_AMOUNT, AGENCY_INVOICE_AMOUNT, TRANSACTION_ID, CURRENCY,
                             STATUS, CREATION_TIME, LAST_MOD_TIME, CREATED_BY, LAST_UPDATED_BY)
                        VALUES (?, ?, ?, 0, ?, '', ?, 0, ?, ?, 0, 0)""")
                .params(topUpId, tpRefNo, amount, amount, currency, now, now)
                .update();
    }

    /** Returns the generated transaction ID. */
    public long insertTransaction(String orderId, String transactionId, int paymentMode, int gatewayId, int productType,
                                  Integer userId, double bookingAmount, double pgPaymentAmount, double serviceCharge,
                                  Double serviceChargePercent, Integer bankStatus, double totalAmount, String currency, int paymentStatus, String jsessionId,
                                  Timestamp now, int fopCustomer, int batchNumber, String documentPath) {
        KeyHolder transactionKey = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO TT_TS_TRANSACTION
                            (ORDER_ID, TRANSACTION_ID, PAYMENT_MODE, PAYMENT_GATEWAY_ID, PRODUCT_TYPE, USER_ID,
                             BOOKING_AMOUNT, PG_PAYMENT_AMOUNT, PG_SERVICE_CHARGE, TOTAL_AMOUNT, ADJUSTMENT_AMOUNT,
                             PAYMENT_CURRENCY, CURRENT_PAYMENT_STATUS, PAYMENT_RESPONSE_CODE, PAYMENT_RESPONSE_DESC,
                             SETTELEMENT_ID, TRANS_TOKEN, DOC_REFERENCE_NO, TRANSACTION_REMARK, JSESSION_ID, BOOKER_ID,
                             CREATED_BY, LAST_UPDATED_BY, CREATION_TIME, LAST_MOD_TIME, FOP_SUPPLIER, FOP_CUSTOMER,
                             BATCH_NUMBER, CROSSSELLING_DISCOUNT, STATUS, RECONCILE_WITH_PG, SETTLEMENT_TYPE,
                             REQUEST_ORIGIN, WALLET_PAYMENT_TYPE, FOP_SUPPLIER2, CUSTOMER_AMOUNT, DOCUMENT_PATH,
                             PG_SERVICE_CHARGE_PERCENT, PG_PAYMENT_STATUS)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, '', '', '', '', '', '', ?, ?, ?, ?, ?, ?, 1, ?, ?,
                                0, 0, 0, 0, 0, 0, 0, 0, ?, ?, ?)""")
                .params(orderId, transactionId, paymentMode, gatewayId, productType, userId,
                        bookingAmount, pgPaymentAmount, serviceCharge, totalAmount, currency,
                        paymentStatus, jsessionId, userId, userId,
                        userId, now, now, fopCustomer, batchNumber, documentPath, serviceChargePercent, bankStatus)
                .update(transactionKey, "ID");
        return key(transactionKey);
    }

    public void insertTransactionDetails(long transactionPk, String tpRefNo, Timestamp now, Integer userId,
                                         int fopCustomer) {
        jdbc.sql("""
                        INSERT INTO TT_TS_TRANSACTION_DETAILS
                            (ID, PRODUCT_BOOKING_REF, CURRENT_BOOKING_STATUS, CURRENT_REFUND_STATUS, LAST_MOD_TIME,
                             LAST_UPDATED_BY, FOP_SUPPLIER, FOP_CUSTOMER, FOP_SUPPLIER2)
                        VALUES (?, ?, 0, 0, ?, ?, 1, ?, 0)""")
                .params(transactionPk, tpRefNo, now, userId, fopCustomer)
                .update();
    }

    /** {@code TAB_SEQUENCE_MANAGER} BatchNumber; 0 when missing or not a number. */
    public int findBatchNumber() {
        return jdbc.sql("SELECT SEQ_VALUE FROM TAB_SEQUENCE_MANAGER WHERE SEQ_NAME = 'BatchNumber' LIMIT 1")
                .query(String.class).optional()
                .map(value -> {
                    try {
                        return Integer.parseInt(value.trim());
                    } catch (NumberFormatException e) {
                        return 0;
                    }
                }).orElse(0);
    }

    // ---------------------------------------------------------------- finish

    public void updateTopUpStatus(String status, String transactionId, Timestamp now, Integer userId, long topUpId) {
        jdbc.sql("""
                        UPDATE TT_TS_AGENCY_TOPUP SET STATUS = ?, TRANSACTION_STATUS = ?, APPROVAL_STATUS = 'P',
                               TRANSACTION_ID = ?, LAST_MOD_TIME = ?, LAST_UPDATED_BY = ?
                        WHERE ID = ?""")
                .params(status, status, transactionId, now, userId, topUpId).update();
    }

    public void updateTopUpInvoice(double amount, String transactionId, int status, Timestamp now, Integer userId,
                                   long topUpId) {
        jdbc.sql("""
                        UPDATE TT_TS_AGENCY_TOPUP_INVOICE SET TXN_AMOUNT = ?, TRANSACTION_ID = ?, STATUS = ?,
                               LAST_MOD_TIME = ?, LAST_UPDATED_BY = ?
                        WHERE ID = ?""")
                .params(amount, transactionId, status, now, userId, topUpId).update();
    }

    public void updateOrderStatus(int status, Timestamp now, long orderPk) {
        jdbc.sql("UPDATE TT_TS_AGENT_ORDER SET ORDER_STATUS = ?, AGENT_BOOKING_STATUS = ?, LAST_MOD_TIME = ? WHERE ID = ?")
                .params(status, status, now, orderPk).update();
    }

    public void updateOrderProductRef(String tpRefNo, String transactionId, Timestamp now, Integer userId,
                                      long orderPk) {
        jdbc.sql("""
                        UPDATE TT_TS_AGENT_ORDER_PRODUCT_REF SET BOOKING_REF_NO = ?, TRANSACTION_ID = ?, LAST_MOD_TIME = ?,
                               LAST_UPDATED_BY = ?
                        WHERE ID = ? AND SEQUENCE = 1""")
                .params(tpRefNo, transactionId, now, userId, orderPk).update();
    }

    public void updateTransactionDetailsStatus(int status, Timestamp now, long transactionPk) {
        jdbc.sql("UPDATE TT_TS_TRANSACTION_DETAILS SET CURRENT_BOOKING_STATUS = ?, LAST_MOD_TIME = ? WHERE ID = ?")
                .params(status, now, transactionPk).update();
    }

    public void insertAdvanceCredit(String tpRefNo, String agencyCode, double amount, Timestamp now, String createdBy,
                                    String paymentMode, String bankRefNo, String paymentType, int financeStatus) {
        jdbc.sql("""
                        INSERT INTO ODEYSYS_AGENCY_ADVANCE_CREDIT
                            (RECEIPT_NO, CUSTOMER_CODE, AMOUNT, CREATION_DATE, CREATED_BY, REVERSE_AMOUNT, PAYMENT_MODE,
                             BANK_REF_NO, PAYMENT_TYPE, ODEYSYS_STATUS, VERIFIED, SYNC_WITH_NTT_STATUS)
                        VALUES (?, ?, ?, ?, ?, 0, ?, ?, ?, ?, 'P', 0)""")
                .params(tpRefNo, agencyCode, amount, now, createdBy, paymentMode, bankRefNo, paymentType, financeStatus)
                .update();
    }

    // ---------------------------------------------------------------- transaction

    public void updatePaymentStatus(long transactionPk, int status) {
        jdbc.sql("UPDATE TT_TS_TRANSACTION SET CURRENT_PAYMENT_STATUS = ? WHERE ID = ?").params(status, transactionPk).update();
    }

    /** Sets the payment status only when it still has the expected one; returns the number of rows updated. */
    public int updatePaymentStatusIfCurrent(long transactionPk, int expectedStatus, int newStatus) {
        return jdbc.sql("UPDATE TT_TS_TRANSACTION SET CURRENT_PAYMENT_STATUS = ? WHERE ID = ? AND CURRENT_PAYMENT_STATUS = ?")
                .params(newStatus, transactionPk, expectedStatus).update();
    }

    /** A started top-up of the agency, found by its transaction id. */
    public Optional<StoredTopUp> findByTransactionId(String agencyCode, String transactionId) {
        return jdbc.sql("""
                        SELECT o.ID, o.ORDER_ID, tp.ID, tp.TP_REF_NO, t.ID, t.TRANSACTION_ID, t.BOOKING_AMOUNT,
                               t.PG_SERVICE_CHARGE, t.PAYMENT_CURRENCY, t.PAYMENT_GATEWAY_ID, t.CURRENT_PAYMENT_STATUS,
                               t.SETTELEMENT_ID, t.TRANS_TOKEN, t.USER_ID
                        FROM TT_TS_TRANSACTION t
                        JOIN TT_TS_AGENT_ORDER o ON o.ORDER_ID = t.ORDER_ID
                        JOIN TT_TS_AGENCY_TOPUP tp ON tp.ORDER_ID = o.ORDER_ID
                        WHERE t.TRANSACTION_ID = ? AND o.AGENCY_ID = ? AND o.ORDER_TYPE = 28""")
                .params(transactionId, agencyCode)
                .query((rs, i) -> new StoredTopUp(new TopUp(rs.getLong(1), rs.getString(2), rs.getLong(3),
                        rs.getString(4), rs.getLong(5), rs.getString(6), rs.getDouble(7), rs.getDouble(8),
                        rs.getString(9)), rs.getInt(10), rs.getInt(11), rs.getString(12), rs.getString(13), rs.getInt(14)))
                .optional();
    }

    public void storeGatewaySession(long transactionPk, String sessionId, String successIndicator) {
        jdbc.sql("UPDATE TT_TS_TRANSACTION SET SETTELEMENT_ID = ?, TRANS_TOKEN = ? WHERE ID = ?")
                .params(sessionId, successIndicator, transactionPk).update();
    }

    public void storeGatewayResult(long transactionPk, String responseCode, String responseDesc, String xid,
                                   String remark, String receipt) {
        jdbc.sql("""
                        UPDATE TT_TS_TRANSACTION SET PAYMENT_RESPONSE_CODE = ?, PAYMENT_RESPONSE_DESC = ?, PAYMENT_XID = ?,
                               TRANSACTION_REMARK = ?, DOC_REFERENCE_NO = ?
                        WHERE ID = ?""")
                .params(responseCode, responseDesc, xid, remark, receipt, transactionPk).update();
    }

    /** One row per gateway call (legacy TT_TS_TRANSACTION_RESPONSES). */
    public void insertGatewayCall(String transactionId, int sequence, String requestType, Timestamp now,
                                  String responseBody) {
        jdbc.sql("""
                        INSERT INTO TT_TS_TRANSACTION_RESPONSES
                            (TRANSACTION_ID, CALL_SEQUENE, TRANSACTION_REQUEST_TYPE, CREATION_TIME, TRANSACTION_RESPONSE_DESC)
                        VALUES (?, ?, ?, ?, ?)""")
                .params(transactionId, sequence, requestType, now, responseBody)
                .update();
    }

    // ---------------------------------------------------------------- wallet audit

    /** Last wallet audit sequence of the organization, read under a row lock; 0 when none. */
    public int lockLastWalletAuditSeq(String organization) {
        return jdbc.sql("""
                        SELECT TXN_SEQ FROM TT_ORG_WALLET_TRANSACTION_AUDIT WHERE ORGANIZATION_ID = ?
                        ORDER BY TXN_SEQ DESC LIMIT 1 FOR UPDATE""")
                .param(organization).query(Integer.class).optional().orElse(0);
    }

    public Optional<Balances> findBalances(String organization) {
        return jdbc.sql("""
                        SELECT WALLET_AMOUNT - COALESCE(TOPUP_REVERSE, 0), TOPUP_BALANCE, CREDIT_LIMIT_BALANCE, CREDIT_LIMIT
                        FROM TT_ORG_FIN_DETAIL WHERE ORGANIZATION_ID = ? LIMIT 1""")
                .param(organization)
                .query((rs, i) -> new Balances(rs.getDouble(1), rs.getDouble(2), rs.getDouble(3), rs.getDouble(4)))
                .optional();
    }

    public void insertWalletAudit(String organization, int sequence, int paymentMode, Timestamp now, double amount,
                                  String currency, double creditLimit, double walletBalance, double topUpBalance,
                                  double creditLimitBalance, String transactionId, Integer userType, Integer userId) {
        jdbc.sql("""
                        INSERT INTO TT_ORG_WALLET_TRANSACTION_AUDIT
                            (ORGANIZATION_ID, TXN_SEQ, PAYMENT_MODE, TXN_DATE_TME, TXN_MODE, TRANSACTION_AMOUNT,
                             TRANSACTION_TYPE, CURRENCY, CREDIT_LIMIT, WALLET_BALANCE, TOPUP_BALANCE, CREDIT_LIMIT_BALANCE,
                             TRANSACTION_ID, TXN_DONE_BY_USER_TYPE, TXN_DONE_BY, LAST_MOD_TIME, LAST_MODIFIED_BY,
                             PRODUCT_NAME, ENTRY_COUNT)
                        VALUES (?, ?, ?, ?, 1, ?, 3, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'TopUp', 1)""")
                .params(organization, sequence, paymentMode, now, amount, currency,
                        creditLimit, walletBalance, topUpBalance,
                        creditLimitBalance, transactionId, userType, userId, now,
                        userId)
                .update();
    }

    private static long key(KeyHolder holder) {
        Number key = holder.getKey();
        if (key == null) {
            throw new IllegalStateException("No generated key");
        }
        return key.longValue();
    }
}
