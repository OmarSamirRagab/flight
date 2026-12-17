package com.odeysys.portal.topup.service;

import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.financial.service.PaymentModePolicy;
import com.odeysys.common.topup.model.StoredTopUp;
import com.odeysys.common.topup.model.TopUp;
import com.odeysys.common.topup.repository.TopUpLedgerRepository;
import com.odeysys.common.topup.repository.TopUpLedgerRepository.Balances;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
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
 * taken under a row lock. The SQL is in {@link TopUpLedgerRepository}; this class decides ids, values and statuses.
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
    /** TT_TS_TRANSACTION.PG_PAYMENT_STATUS of a new bank payment; legacy never moves it on for a top-up. */
    static final int BANK_STATUS_INITIAL = 1;

    private static final String ALNUM = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final TopUpLedgerRepository repository;

    /** Legacy {@code booking.ref.pref}: prefix of top-up references and transaction ids. */
    @Value("${odeysys.portal.booking-ref-prefix}")
    private String refPrefix;

    /**
     * Creates the order, top-up, invoice and transaction rows of a new top-up.
     *
     * @param chargePercent bank charge % that gave {@code surcharge}, kept on the transaction; null when none applies
     * @param paymentMode   1 = cash, otherwise the payment gateway id (14, 16) or 0 (Fawry, as legacy)
     * @param documentPath  stored receipt of a cash top-up, or null
     */
    public TopUp start(PortalSessionUser user, double amount, double surcharge, Double chargePercent, int paymentMode,
                       String receiptNo, String remarks, String documentPath, String jsessionId) {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        String currency = user.getAgencyCurrency();
        String orderId = (user.getAgencyCode() + first3(user.getAgencyName()) + first3(user.getBranchName()) + "ORD"
                + suffix()).toUpperCase(Locale.ROOT);

        long orderPk = repository.insertOrder(orderId, user.getAgencyCode(), user.getBranchCode(), ORDER_TYPE_TOP_UP,
                amount, currency, now, user.getUserId());
        repository.insertOrderProductRef(orderPk, ORDER_TYPE_TOP_UP, now, user.getUserId());

        String tpRefNo = refPrefix + "-TOP-F" + suffix();
        long topUpId = repository.insertTopUp(tpRefNo, orderId, user.getAgencyCode(), user.getBranchId(),
                String.valueOf(user.getUserId()), currency, amount, now, remarks == null ? "" : remarks, receiptNo);
        repository.insertTopUpInvoice(topUpId, tpRefNo, amount, currency, now);

        String transactionId = refPrefix + "-TR" + suffix();
        boolean cash = paymentMode == 1;
        long transactionPk = repository.insertTransaction(orderId, transactionId, paymentMode, cash ? 0 : paymentMode,
                ORDER_TYPE_TOP_UP, user.getUserId(), amount, cash ? 0 : amount + surcharge, surcharge,
                chargePercent, PaymentModePolicy.isBank(paymentMode) ? BANK_STATUS_INITIAL : null, amount + surcharge, currency, cash ? PAYMENT_SUCCESS : PAYMENT_INITIATED, jsessionId, now,
                cash ? 1 : 0, repository.findBatchNumber(), documentPath);
        repository.insertTransactionDetails(transactionPk, tpRefNo, now, user.getUserId(), cash ? 1 : 0);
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
        repository.updateTopUpStatus(status, topUp.transactionId(), now, user.getUserId(), topUp.topUpId());
        repository.updateTopUpInvoice(topUp.amount(), topUp.transactionId(), Integer.parseInt(status), now,
                user.getUserId(), topUp.topUpId());
        repository.updateOrderStatus(Integer.parseInt(status), now, topUp.orderPk());
        repository.updateOrderProductRef(topUp.tpRefNo(), topUp.transactionId(), now, user.getUserId(),
                topUp.orderPk());
        repository.updateTransactionDetailsStatus(Integer.parseInt(status), now, topUp.transactionPk());
        if (!success) {
            return;
        }
        recordWalletAudit(user, topUp, paymentMode);
        if (!advanceCredit) {
            return;
        }
        repository.insertAdvanceCredit(topUp.tpRefNo(), user.getAgencyCode(), topUp.amount(), now,
                String.valueOf(user.getUserId()), paymentMode == 1 ? "C" : "A", bankRefNo, paymentType, financeStatus);
    }

    /** Payment status of the transaction (TT_TS_TRANSACTION.CURRENT_PAYMENT_STATUS). */
    public void setPaymentStatus(long transactionPk, int status) {
        repository.updatePaymentStatus(transactionPk, status);
    }

    /**
     * Moves the transaction from one status to another only if it still has the expected status; false when another
     * request got there first. This is what makes a payment confirmation run once.
     */
    public boolean claim(long transactionPk, int expectedStatus, int newStatus) {
        return repository.updatePaymentStatusIfCurrent(transactionPk, expectedStatus, newStatus) == 1;
    }

    /** A started top-up of the caller's agency, found by its transaction id. */
    public Optional<StoredTopUp> findByTransactionId(String agencyCode, String transactionId) {
        return repository.findByTransactionId(agencyCode, transactionId);
    }

    /** Keeps the gateway session and the proof value the gateway will return on success. */
    public void storeGatewaySession(long transactionPk, String sessionId, String successIndicator) {
        repository.storeGatewaySession(transactionPk, sessionId, successIndicator);
    }

    public void storeGatewayResult(long transactionPk, String responseCode, String responseDesc, String xid,
                                   String remark, String receipt) {
        repository.storeGatewayResult(transactionPk, responseCode, responseDesc, xid, remark, receipt);
    }

    /** One row per gateway call (legacy TT_TS_TRANSACTION_RESPONSES). */
    public void logGatewayCall(String transactionId, int sequence, String requestType, String responseBody) {
        repository.insertGatewayCall(transactionId, sequence, requestType, Timestamp.valueOf(LocalDateTime.now()),
                responseBody);
    }

    /** Wallet audit entry (TT_ORG_WALLET_TRANSACTION_AUDIT), next sequence taken under a lock. */
    private void recordWalletAudit(PortalSessionUser user, TopUp topUp, int paymentMode) {
        String organization = user.getAgencyCode();
        int last = repository.lockLastWalletAuditSeq(organization);
        Balances balances = repository.findBalances(organization).orElse(new Balances(0, 0, 0, 0));
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        repository.insertWalletAudit(organization, last + 1, paymentMode, now, money(user, topUp.total()),
                topUp.currency(), balances.creditLimit(), balances.wallet() + topUp.amount(),
                balances.topUp() + topUp.amount(), balances.creditBalance(), topUp.transactionId(),
                user.getUserType(), user.getUserId());
    }

    /** Legacy rounding of the audited amount: up to a whole number when round-up is off, else the currency decimals. */
    private static double money(PortalSessionUser user, double value) {
        if (user.getRoundUpStatus() == 0) {
            return Math.ceil(value);
        }
        return BigDecimal.valueOf(value).setScale(Math.max(0, user.getActualDecimalCount()), RoundingMode.HALF_UP)
                .doubleValue();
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
}
