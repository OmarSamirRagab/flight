package com.odeysys.common.bookingpayment.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Optional;

/** SQL of the agency wallet ({@code TT_ORG_FIN_DETAIL}) and its audit ({@code TT_ORG_WALLET_TRANSACTION_AUDIT}). */
@Repository
@RequiredArgsConstructor
public class WalletRepository {

    /** Legacy {@code WalletTransactionType.BOOKING}. */
    private static final int BOOKING = 0;

    private static final String SELECT = """
            SELECT WALLET_AMOUNT, TOPUP_BALANCE, CREDIT_LIMIT_BALANCE, CREDIT_LIMIT, ODEYSYS_OS, TOPUP_REVERSE,
                   CREDIT_AGENCY, IS_BLOCKED, CREDIT_TERMS, CREDIT_TERMS_DATE, ODEYSYS_OS_THRESHOLD
            FROM TT_ORG_FIN_DETAIL WHERE ORGANIZATION_ID = ?""";

    private final JdbcClient jdbc;

    public record Wallet(BigDecimal wallet, BigDecimal topUp, BigDecimal creditBalance, BigDecimal creditLimit,
                         BigDecimal outstanding, BigDecimal topUpReverse, boolean creditAgency, boolean blocked,
                         Integer creditTerms, LocalDateTime creditTermsDate, int outstandingThreshold) {

        /** Legacy {@code fetchCreditLimitFromList}: the wallet without the top-ups being reversed. */
        public BigDecimal available() {
            return wallet.subtract(topUpReverse);
        }
    }

    /** Amounts added to the wallet columns (negative = debit); {@code creditTermsDate} null keeps the stored one. */
    public record Change(BigDecimal wallet, BigDecimal topUp, BigDecimal creditBalance, BigDecimal outstanding,
                         LocalDateTime creditTermsDate) {
    }

    public Optional<Wallet> find(String organization) {
        return jdbc.sql(SELECT).param(organization).query(WalletRepository::map).optional();
    }

    /** The same row, locked until the transaction ends. */
    public Optional<Wallet> lock(String organization) {
        return jdbc.sql(SELECT + " FOR UPDATE").param(organization).query(WalletRepository::map).optional();
    }

    private static Wallet map(ResultSet rs, int row) throws SQLException {
        Timestamp terms = rs.getTimestamp(10);
        return new Wallet(nz(rs.getBigDecimal(1)), nz(rs.getBigDecimal(2)), nz(rs.getBigDecimal(3)),
                nz(rs.getBigDecimal(4)), nz(rs.getBigDecimal(5)), nz(rs.getBigDecimal(6)), rs.getInt(7) != 0,
                rs.getBoolean(8), rs.getObject(9, Integer.class), terms == null ? null : terms.toLocalDateTime(),
                rs.getInt(11));
    }

    public void block(String organization) {
        jdbc.sql("UPDATE TT_ORG_FIN_DETAIL SET IS_BLOCKED = 1 WHERE ORGANIZATION_ID = ?").param(organization).update();
    }

    /** {@code TT_TS_AGENT_STAFF.CREDIT_LIMIT}: the agent's share of the wallet in %, as text. */
    public Optional<String> findAgentShare(int userId) {
        return jdbc.sql("SELECT COALESCE(CREDIT_LIMIT, '') FROM TT_TS_AGENT_STAFF WHERE USER_ID = ?").param(userId)
                .query(String.class).list().stream().findFirst();
    }

    /** Legacy {@code walletQueryForRelativeUpdate}; {@code LAST_MOD_TIME} is a text column. */
    public int apply(String organization, Change change, int userId, String transactionId, String now) {
        return jdbc.sql("""
                        UPDATE TT_ORG_FIN_DETAIL SET WALLET_AMOUNT = WALLET_AMOUNT + ?,
                            TOPUP_BALANCE = TOPUP_BALANCE + ?, CREDIT_LIMIT_BALANCE = CREDIT_LIMIT_BALANCE + ?,
                            ODEYSYS_OS = ODEYSYS_OS + ?, CREDIT_TERMS_DATE = COALESCE(?, CREDIT_TERMS_DATE),
                            LAST_UPDATED_BY = ?, LAST_MOD_TIME = ?, LAST_TRANSACTION_ID = ?, LAST_TRANSACTION_TYPE = ?
                        WHERE ORGANIZATION_ID = ?""")
                .params(change.wallet(), change.topUp(), change.creditBalance(), change.outstanding(),
                        change.creditTermsDate() == null ? null : Timestamp.valueOf(change.creditTermsDate()), userId,
                        now, transactionId, BOOKING, organization)
                .update();
    }

    /** Last audit sequence of the organization, locked so two payments never take the same one; 0 when none. */
    public int lockLastAuditSequence(String organization) {
        return jdbc.sql("""
                        SELECT TXN_SEQ FROM TT_ORG_WALLET_TRANSACTION_AUDIT WHERE ORGANIZATION_ID = ?
                        ORDER BY TXN_SEQ DESC LIMIT 1 FOR UPDATE""")
                .param(organization).query(Integer.class).optional().orElse(0);
    }

    /** Legacy {@code processWalletTransactionAudit} of a flight: type 0 online booking, mode 0 debit. */
    public void insertBookingAudit(String organization, int sequence, int paymentMode, BigDecimal amount,
                                   String currency, Wallet balances, String transactionId, int userType, int userId,
                                   Timestamp now) {
        jdbc.sql("""
                        INSERT INTO TT_ORG_WALLET_TRANSACTION_AUDIT
                            (ORGANIZATION_ID, TXN_SEQ, PAYMENT_MODE, TXN_DATE_TME, TXN_MODE, TRANSACTION_AMOUNT,
                             TRANSACTION_TYPE, CURRENCY, CREDIT_LIMIT, WALLET_BALANCE, TOPUP_BALANCE,
                             CREDIT_LIMIT_BALANCE, TRANSACTION_ID, TXN_DONE_BY_USER_TYPE, TXN_DONE_BY, LAST_MOD_TIME,
                             LAST_MODIFIED_BY, PRODUCT_NAME, ENTRY_COUNT)
                        VALUES (?, ?, ?, ?, 0, ?, 0, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'Flight', 1)""")
                .params(organization, sequence, paymentMode, now, amount, currency, balances.creditLimit(),
                        balances.available(), balances.topUp(), balances.creditBalance(), transactionId, userType,
                        userId, now, userId)
                .update();
    }

    private static BigDecimal nz(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
