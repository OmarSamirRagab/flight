package com.odeysys.portal.topup;

import com.odeysys.portal.auth.session.PortalSessionUser;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;

/**
 * The database rows of a wallet top-up, written in the legacy layout so the legacy admin screens keep approving them:
 * agent order (type 28) + product ref, {@code TT_TS_AGENCY_TOPUP} + invoice, {@code TT_TS_TRANSACTION} + details, the
 * wallet audit entry and the advance-credit row finance approves. Differences from legacy: the wallet audit is written
 * once, after the payment succeeded (legacy wrote it before charging and again after), and its sequence number is
 * taken under a row lock.
 */
@Component
@RequiredArgsConstructor
public class TopUpLedger {

    static final int ORDER_TYPE_TOP_UP = 28;
    /** TT_TS_TRANSACTION.CURRENT_PAYMENT_STATUS values. */
    static final int PAYMENT_INITIATED = 4;
    static final int PAYMENT_SUCCESS = 5;
    static final int PAYMENT_FAILED = 6;
    static final int PAYMENT_AUTHORIZING = 8;
    static final int PAYMENT_CANCELLED = 10;

    private static final String ALNUM = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcClient jdbc;

    /** Legacy {@code booking.ref.pref}: prefix of top-up references and transaction ids. */
    @Value("${odeysys.portal.booking-ref-prefix}")
    private String refPrefix;

    /** What a started top-up created. */
    public record TopUp(long orderPk, String orderId, long topUpId, String tpRefNo, long transactionPk,
                        String transactionId, double amount, double surcharge, String currency) {
        public double total() {
            return amount + surcharge;
        }
    }

    /**
     * Creates the order, top-up, invoice and transaction rows of a new top-up.
     *
     * @param paymentMode   1 = cash, otherwise the payment gateway id (14, 16) or 0 (Fawry, as legacy)
     * @param documentPath  stored receipt of a cash top-up, or null
     */
    public TopUp start(PortalSessionUser user, double amount, double surcharge, int paymentMode, String receiptNo,
                       String remarks, String documentPath, String jsessionId) {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        String currency = user.getAgencyCurrency();
        String orderId = (user.getAgencyCode() + first3(user.getAgencyName()) + first3(user.getBranchName()) + "ORD"
                + suffix()).toUpperCase(Locale.ROOT);

        KeyHolder orderKey = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO TT_TS_AGENT_ORDER
                            (ORDER_ID, AGENCY_ID, BRANCH_ID, ORDER_TYPE, ORDER_STATUS, ORDER_TOTAL, ORDER_CURRENCY,
                             CREATION_TIME, CREATED_BY, LAST_UPDATED_BY, LAST_MOD_TIME, AGENT_BOOKING_STATUS, PLACED_IN_QUEUE,
                             ODEYSYS_BOOKING_STATUS, LOCKED_STATUS, LAST_LOCK_ACQUIRED_BY, AGENT_OR_MANAGER_ID)
                        VALUES (?, ?, ?, ?, 0, ?, ?, ?, ?, ?, ?, 0, 0, 0, 0, 0, 0)""")
                .params(orderId, user.getAgencyCode(), user.getBranchCode(), ORDER_TYPE_TOP_UP, amount, currency, now,
                        user.getUserId(), user.getUserId(), now)
                .update(orderKey, "ID");
        long orderPk = key(orderKey);
        jdbc.sql("""
                        INSERT INTO TT_TS_AGENT_ORDER_PRODUCT_REF
                            (ID, SEQUENCE, ORDER_TYPE, PRODUCT_TYPE, BOOKED_FROM, CREATION_TIME, CREATED_BY,
                             AGENT_BOOKING_STATUS, TTHREE_BOOKING_STATUS)
                        VALUES (?, 1, ?, ?, 0, ?, ?, 0, 0)""")
                .params(orderPk, ORDER_TYPE_TOP_UP, ORDER_TYPE_TOP_UP, now, user.getUserId())
                .update();

        String tpRefNo = refPrefix + "-TOP-F" + suffix();
        KeyHolder topUpKey = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO TT_TS_AGENCY_TOPUP
                            (TP_REF_NO, ORDER_ID, AGENCY_ID, BRANCH_ID, AGENT_ID, CURRENCY_CODE, AMOUNT, STATUS,
                             TRANSACTION_STATUS, CREATION_TIME, LAST_MOD_TIME, CREATED_BY, LAST_UPDATED_BY,
                             TOP_UP_REMARK, RECIEPT_NUMBER)
                        VALUES (?, ?, ?, ?, ?, ?, ?, '0', '0', ?, ?, 0, 0, ?, ?)""")
                .params(tpRefNo, orderId, user.getAgencyCode(), user.getBranchId(), String.valueOf(user.getUserId()),
                        currency, amount, now, now, remarks == null ? "" : remarks, receiptNo)
                .update(topUpKey, "ID");
        long topUpId = key(topUpKey);
        jdbc.sql("""
                        INSERT INTO TT_TS_AGENCY_TOPUP_INVOICE
                            (ID, TP_REF_NO, TOPUP_AMOUNT, TXN_AMOUNT, AGENCY_INVOICE_AMOUNT, TRANSACTION_ID, CURRENCY,
                             STATUS, CREATION_TIME, LAST_MOD_TIME, CREATED_BY, LAST_UPDATED_BY)
                        VALUES (?, ?, ?, 0, ?, '', ?, 0, ?, ?, 0, 0)""")
                .params(topUpId, tpRefNo, amount, amount, currency, now, now)
                .update();

        String transactionId = refPrefix + "-TR" + suffix();
        boolean cash = paymentMode == 1;
        KeyHolder transactionKey = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO TT_TS_TRANSACTION
                            (ORDER_ID, TRANSACTION_ID, PAYMENT_MODE, PAYMENT_GATEWAY_ID, PRODUCT_TYPE, USER_ID,
                             BOOKING_AMOUNT, PG_PAYMENT_AMOUNT, PG_SERVICE_CHARGE, TOTAL_AMOUNT, ADJUSTMENT_AMOUNT,
                             PAYMENT_CURRENCY, CURRENT_PAYMENT_STATUS, PAYMENT_RESPONSE_CODE, PAYMENT_RESPONSE_DESC,
                             SETTELEMENT_ID, TRANS_TOKEN, DOC_REFERENCE_NO, TRANSACTION_REMARK, JSESSION_ID, BOOKER_ID,
                             CREATED_BY, LAST_UPDATED_BY, CREATION_TIME, LAST_MOD_TIME, FOP_SUPPLIER, FOP_CUSTOMER,
                             BATCH_NUMBER, CROSSSELLING_DISCOUNT, STATUS, RECONCILE_WITH_PG, SETTLEMENT_TYPE,
                             REQUEST_ORIGIN, WALLET_PAYMENT_TYPE, FOP_SUPPLIER2, CUSTOMER_AMOUNT, DOCUMENT_PATH)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, '', '', '', '', '', '', ?, ?, ?, ?, ?, ?, 1, ?, ?,
                                0, 0, 0, 0, 0, 0, 0, 0, ?)""")
                .params(orderId, transactionId, paymentMode, cash ? 0 : paymentMode, ORDER_TYPE_TOP_UP, user.getUserId(),
                        amount, cash ? 0 : amount + surcharge, surcharge, amount + surcharge, currency,
                        cash ? PAYMENT_SUCCESS : PAYMENT_INITIATED, jsessionId, user.getUserId(), user.getUserId(),
                        user.getUserId(), now, now, cash ? 1 : 0, batchNumber(), documentPath)
                .update(transactionKey, "ID");
        long transactionPk = key(transactionKey);
        jdbc.sql("""
                        INSERT INTO TT_TS_TRANSACTION_DETAILS
                            (ID, PRODUCT_BOOKING_REF, CURRENT_BOOKING_STATUS, CURRENT_REFUND_STATUS, LAST_MOD_TIME,
                             LAST_UPDATED_BY, FOP_SUPPLIER, FOP_CUSTOMER, FOP_SUPPLIER2)
                        VALUES (?, ?, 0, 0, ?, ?, 1, ?, 0)""")
                .params(transactionPk, tpRefNo, now, user.getUserId(), cash ? 1 : 0)
                .update();
        return new TopUp(orderPk, orderId, topUpId, tpRefNo, transactionPk, transactionId, amount, surcharge, currency);
    }

    /**
     * Records the outcome: top-up, invoice, order and transaction statuses (2 = success, 4 = failed, approval
     * pending), and on success the wallet audit entry and the advance-credit row finance approves.
     */
    public void finish(PortalSessionUser user, TopUp topUp, boolean success, int paymentMode, String bankRefNo,
                       String paymentType, int financeStatus) {
        finish(user, topUp, success, paymentMode, bankRefNo, paymentType, financeStatus, true);
    }

    /** Same; {@code advanceCredit} false when the advance-credit row already exists (Fawry writes it up front). */
    public void finish(PortalSessionUser user, TopUp topUp, boolean success, int paymentMode, String bankRefNo,
                       String paymentType, int financeStatus, boolean advanceCredit) {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        String status = success ? "2" : "4";
        jdbc.sql("""
                        UPDATE TT_TS_AGENCY_TOPUP SET STATUS = ?, TRANSACTION_STATUS = ?, APPROVAL_STATUS = 'P',
                               TRANSACTION_ID = ?, LAST_MOD_TIME = ?, LAST_UPDATED_BY = ?
                        WHERE ID = ?""")
                .params(status, status, topUp.transactionId(), now, user.getUserId(), topUp.topUpId()).update();
        jdbc.sql("""
                        UPDATE TT_TS_AGENCY_TOPUP_INVOICE SET TXN_AMOUNT = ?, TRANSACTION_ID = ?, STATUS = ?,
                               LAST_MOD_TIME = ?, LAST_UPDATED_BY = ?
                        WHERE ID = ?""")
                .params(topUp.amount(), topUp.transactionId(), Integer.parseInt(status), now, user.getUserId(),
                        topUp.topUpId()).update();
        jdbc.sql("UPDATE TT_TS_AGENT_ORDER SET ORDER_STATUS = ?, AGENT_BOOKING_STATUS = ?, LAST_MOD_TIME = ? WHERE ID = ?")
                .params(Integer.parseInt(status), Integer.parseInt(status), now, topUp.orderPk()).update();
        jdbc.sql("""
                        UPDATE TT_TS_AGENT_ORDER_PRODUCT_REF SET BOOKING_REF_NO = ?, TRANSACTION_ID = ?, LAST_MOD_TIME = ?,
                               LAST_UPDATED_BY = ?
                        WHERE ID = ? AND SEQUENCE = 1""")
                .params(topUp.tpRefNo(), topUp.transactionId(), now, user.getUserId(), topUp.orderPk()).update();
        jdbc.sql("UPDATE TT_TS_TRANSACTION_DETAILS SET CURRENT_BOOKING_STATUS = ?, LAST_MOD_TIME = ? WHERE ID = ?")
                .params(Integer.parseInt(status), now, topUp.transactionPk()).update();
        if (!success) {
            return;
        }
        recordWalletAudit(user, topUp, paymentMode);
        if (!advanceCredit) {
            return;
        }
        jdbc.sql("""
                        INSERT INTO ODEYSYS_AGENCY_ADVANCE_CREDIT
                            (RECEIPT_NO, CUSTOMER_CODE, AMOUNT, CREATION_DATE, CREATED_BY, REVERSE_AMOUNT, PAYMENT_MODE,
                             BANK_REF_NO, PAYMENT_TYPE, ODEYSYS_STATUS, VERIFIED, SYNC_WITH_NTT_STATUS)
                        VALUES (?, ?, ?, ?, ?, 0, ?, ?, ?, ?, 'P', 0)""")
                .params(topUp.tpRefNo(), user.getAgencyCode(), topUp.amount(), now, String.valueOf(user.getUserId()),
                        paymentMode == 1 ? "C" : "A", bankRefNo, paymentType, financeStatus)
                .update();
    }

    /** Payment status of the transaction (TT_TS_TRANSACTION.CURRENT_PAYMENT_STATUS). */
    public void setPaymentStatus(long transactionPk, int status) {
        jdbc.sql("UPDATE TT_TS_TRANSACTION SET CURRENT_PAYMENT_STATUS = ? WHERE ID = ?").params(status, transactionPk).update();
    }

    /**
     * Moves the transaction from one status to another only if it still has the expected status; false when another
     * request got there first. This is what makes a payment confirmation run once.
     */
    public boolean claim(long transactionPk, int expectedStatus, int newStatus) {
        return jdbc.sql("UPDATE TT_TS_TRANSACTION SET CURRENT_PAYMENT_STATUS = ? WHERE ID = ? AND CURRENT_PAYMENT_STATUS = ?")
                .params(newStatus, transactionPk, expectedStatus).update() == 1;
    }

    /** A started top-up of the caller's agency, found by its transaction id. */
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

    public record StoredTopUp(TopUp topUp, int gatewayId, int paymentStatus, String sessionId, String successIndicator,
                              int userId) {
    }

    /** Keeps the gateway session and the proof value the gateway will return on success. */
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
    public void logGatewayCall(String transactionId, int sequence, String requestType, String responseBody) {
        jdbc.sql("""
                        INSERT INTO TT_TS_TRANSACTION_RESPONSES
                            (TRANSACTION_ID, CALL_SEQUENE, TRANSACTION_REQUEST_TYPE, CREATION_TIME, TRANSACTION_RESPONSE_DESC)
                        VALUES (?, ?, ?, ?, ?)""")
                .params(transactionId, sequence, requestType, Timestamp.valueOf(LocalDateTime.now()), responseBody)
                .update();
    }

    /** Wallet audit entry (TT_ORG_WALLET_TRANSACTION_AUDIT), next sequence taken under a lock. */
    private void recordWalletAudit(PortalSessionUser user, TopUp topUp, int paymentMode) {
        String organization = user.getAgencyCode();
        Integer last = jdbc.sql("""
                        SELECT TXN_SEQ FROM TT_ORG_WALLET_TRANSACTION_AUDIT WHERE ORGANIZATION_ID = ?
                        ORDER BY TXN_SEQ DESC LIMIT 1 FOR UPDATE""")
                .param(organization).query(Integer.class).optional().orElse(0);
        record Balances(double wallet, double topUp, double creditBalance, double creditLimit) {
        }
        Balances balances = jdbc.sql("""
                        SELECT WALLET_AMOUNT - COALESCE(TOPUP_REVERSE, 0), TOPUP_BALANCE, CREDIT_LIMIT_BALANCE, CREDIT_LIMIT
                        FROM TT_ORG_FIN_DETAIL WHERE ORGANIZATION_ID = ? LIMIT 1""")
                .param(organization)
                .query((rs, i) -> new Balances(rs.getDouble(1), rs.getDouble(2), rs.getDouble(3), rs.getDouble(4)))
                .optional().orElse(new Balances(0, 0, 0, 0));
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        jdbc.sql("""
                        INSERT INTO TT_ORG_WALLET_TRANSACTION_AUDIT
                            (ORGANIZATION_ID, TXN_SEQ, PAYMENT_MODE, TXN_DATE_TME, TXN_MODE, TRANSACTION_AMOUNT,
                             TRANSACTION_TYPE, CURRENCY, CREDIT_LIMIT, WALLET_BALANCE, TOPUP_BALANCE, CREDIT_LIMIT_BALANCE,
                             TRANSACTION_ID, TXN_DONE_BY_USER_TYPE, TXN_DONE_BY, LAST_MOD_TIME, LAST_MODIFIED_BY,
                             PRODUCT_NAME, ENTRY_COUNT)
                        VALUES (?, ?, ?, ?, 1, ?, 3, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'TopUp', 1)""")
                .params(organization, last + 1, paymentMode, now, money(user, topUp.total()), topUp.currency(),
                        balances.creditLimit(), balances.wallet() + topUp.amount(), balances.topUp() + topUp.amount(),
                        balances.creditBalance(), topUp.transactionId(), user.getUserType(), user.getUserId(), now,
                        user.getUserId())
                .update();
    }

    /** Legacy rounding of the audited amount: up to a whole number when round-up is off, else the currency decimals. */
    private static double money(PortalSessionUser user, double value) {
        if (user.getRoundUpStatus() == 0) {
            return Math.ceil(value);
        }
        return BigDecimal.valueOf(value).setScale(Math.max(0, user.getActualDecimalCount()), RoundingMode.HALF_UP)
                .doubleValue();
    }

    private int batchNumber() {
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

    /** yyMMdd + 6 random letters/digits (legacy CommonPortalUtil.getRandomIdForOrder). */
    private static String suffix() {
        StringBuilder random = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            random.append(ALNUM.charAt(RANDOM.nextInt(ALNUM.length())));
        }
        return LocalDate.now().format(DateTimeFormatter.ofPattern("yyMMdd")) + random;
    }

    private static String first3(String value) {
        if (value == null) {
            return "";
        }
        String compact = value.replaceAll("\\s", "");
        return compact.length() > 3 ? compact.substring(0, 3) : compact;
    }

    private static long key(KeyHolder holder) {
        Number key = holder.getKey();
        if (key == null) {
            throw new IllegalStateException("No generated key");
        }
        return key.longValue();
    }
}
