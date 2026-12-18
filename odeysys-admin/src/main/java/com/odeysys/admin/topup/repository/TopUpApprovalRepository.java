package com.odeysys.admin.topup.repository;

import com.odeysys.admin.topup.model.TopUpCredit;
import com.odeysys.common.bookingpayment.repository.WalletRepository.Wallet;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

/** The rows an approval or rejection changes. Every method belongs to one transaction. */
@Repository
@RequiredArgsConstructor
public class TopUpApprovalRepository {

    /** Legacy {@code WalletTransactionType.TOPUP}. */
    private static final int TOP_UP = 2;
    private static final int BRANCH = 2;
    private static final int AGENT = 3;

    private final JdbcClient jdbc;

    /** @param organization the agency or branch whose wallet it is */
    public record StoredTopUp(String refNo, String organization, BigDecimal amount, Integer status, String approvalStatus,
                              String currency, String transactionId) {

        /** Sent for approval and not decided yet; a top-up still to be paid online has no approval status. */
        public boolean isPending() {
            return status != null && status == 0 && "P".equalsIgnoreCase(approvalStatus);
        }
    }

    /** Locks the top-up, so that it is decided once. Empty when the agency or branch is not of the user's branches now. */
    public Optional<StoredTopUp> lock(String refNo, Integer branchesOfUserId) {
        // Locked alone: the rows of the agency and its group are shared with everything else.
        Optional<StoredTopUp> found = jdbc.sql("""
                        SELECT ob.RECEIPT_NO, ob.CUSTOMER_CODE, ob.AMOUNT, ob.ODEYSYS_STATUS, ta.APPROVAL_STATUS, ta.CURRENCY_CODE,
                            ta.ORDER_ID
                        FROM ODEYSYS_AGENCY_ADVANCE_CREDIT ob JOIN TT_TS_AGENCY_TOPUP ta ON ta.TP_REF_NO = ob.RECEIPT_NO
                        WHERE ob.RECEIPT_NO = ? FOR UPDATE""")
                .param(refNo)
                .query((rs, i) -> new StoredTopUp(rs.getString(1), rs.getString(2), rs.getBigDecimal(3),
                        rs.getObject(4, Integer.class), rs.getString(5), rs.getString(6), findTransactionId(rs.getString(7))))
                .optional();
        return found.filter(topUp -> branchesOfUserId == null || isInBranches(topUp.organization(), branchesOfUserId));
    }

    private String findTransactionId(String orderId) {
        return jdbc.sql("SELECT TRANSACTION_ID FROM TT_TS_TRANSACTION WHERE ORDER_ID = ? ORDER BY ID DESC LIMIT 1")
                .param(orderId).query(String.class).optional().orElse(null);
    }

    /** The agency or branch is, or belongs to, a branch the user is assigned to. */
    public boolean isInBranches(String organization, int userId) {
        return jdbc.sql("""
                        SELECT COUNT(*) FROM TT_ORGANIZATION o
                        JOIN TT_USER_GROUP g ON g.GROUP_ID = o.GROUP_ID
                        JOIN TT_GROUP_USER_MAPPING own ON own.GROUP_ID IN (g.GROUP_ID, g.PARENT_GROUP)
                        WHERE o.ORGANIZATION_ID = ? AND own.USER_ID = ?""")
                .param(organization).param(userId).query(Long.class).single() > 0;
    }

    public void decide(String refNo, boolean approved, String remark, String decidedBy, LocalDateTime now) {
        jdbc.sql("UPDATE TT_TS_AGENCY_TOPUP SET APPROVAL_STATUS = ?, REMARK = ? WHERE TP_REF_NO = ?")
                .param(approved ? "Y" : "N").param(remark).param(refNo).update();
        jdbc.sql("""
                        UPDATE ODEYSYS_AGENCY_ADVANCE_CREDIT SET ODEYSYS_STATUS = ?, APPROVED_DATE = ?, APPROVED_BY = ?
                        WHERE RECEIPT_NO = ?""")
                .param(approved ? 1 : 2).param(now).param(decidedBy).param(refNo).update();
    }

    /** Legacy {@code walletQueryForRelativeUpdate}; {@code LAST_MOD_TIME} is a text column. */
    public void credit(StoredTopUp topUp, TopUpCredit credit, boolean unblock, int userId, LocalDateTime now) {
        jdbc.sql("""
                        UPDATE TT_ORG_FIN_DETAIL SET WALLET_AMOUNT = COALESCE(WALLET_AMOUNT, 0) + ?,
                            TOPUP_BALANCE = COALESCE(TOPUP_BALANCE, 0) + ?,
                            CREDIT_LIMIT_BALANCE = COALESCE(CREDIT_LIMIT_BALANCE, 0) + ?, ODEYSYS_OS = COALESCE(ODEYSYS_OS, 0) - ?,
                            IS_BLOCKED = CASE WHEN ? = 1 THEN 0 ELSE IS_BLOCKED END,
                            LAST_UPDATED_BY = ?, LAST_MOD_TIME = ?, LAST_TRANSACTION_ID = ?, LAST_TRANSACTION_TYPE = ?
                        WHERE ORGANIZATION_ID = ?""")
                .param(credit.amount()).param(credit.topUp()).param(credit.settled()).param(credit.settled())
                .param(unblock ? 1 : 0).param(userId).param(now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")))
                .param(topUp.transactionId() == null ? topUp.refNo() : topUp.transactionId()).param(TOP_UP)
                .param(topUp.organization())
                .update();
    }

    public void insertSettlement(StoredTopUp topUp, TopUpCredit credit, LocalDateTime now) {
        jdbc.sql("""
                        INSERT INTO SETTLEMENT_DETAILS (REF_NO, AGENCY_CODE, TOTAL_AMOUNT, SETTLEMENT_AMOUNT, TOPUP_AMOUNT,
                            CREATION_TIME, LAST_MOD_TIME, SETTLEMENT_TYPE)
                        VALUES (?, ?, ?, ?, ?, ?, ?, 0)""")
                .param(topUp.refNo()).param(topUp.organization()).param(credit.amount()).param(credit.settled())
                .param(credit.topUp().max(BigDecimal.ZERO)).param(now).param(now)
                .update();
    }

    /** The entry was written with the request; now it gets the balances after the approval. False when there is none. */
    public boolean updateWalletAudit(StoredTopUp topUp, Wallet after, int userId, LocalDateTime now) {
        return jdbc.sql("""
                        UPDATE TT_ORG_WALLET_TRANSACTION_AUDIT SET WALLET_BALANCE = ?, TOPUP_BALANCE = ?, CREDIT_LIMIT = ?,
                            CREDIT_LIMIT_BALANCE = ?, LAST_MODIFIED_BY = ?, LAST_MOD_TIME = ?, TXN_DATE_TME = ?
                        WHERE TRANSACTION_ID = ? AND ORGANIZATION_ID = ?""")
                .param(after.wallet()).param(after.topUp()).param(after.creditLimit()).param(after.creditBalance())
                .param(userId).param(now).param(now).param(topUp.transactionId()).param(topUp.organization())
                .update() > 0;
    }

    public void insertWalletAudit(StoredTopUp topUp, int sequence, Wallet after, int userId, LocalDateTime now) {
        jdbc.sql("""
                        INSERT INTO TT_ORG_WALLET_TRANSACTION_AUDIT (ORGANIZATION_ID, TXN_SEQ, PAYMENT_MODE, TXN_DATE_TME, TXN_MODE,
                            TRANSACTION_AMOUNT, TRANSACTION_TYPE, CURRENCY, CREDIT_LIMIT, WALLET_BALANCE, TOPUP_BALANCE,
                            CREDIT_LIMIT_BALANCE, TRANSACTION_ID, TXN_DONE_BY_USER_TYPE, TXN_DONE_BY, LAST_MOD_TIME,
                            LAST_MODIFIED_BY, PRODUCT_NAME, ENTRY_COUNT)
                        VALUES (?, ?, 2, ?, 1, ?, 3, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'TopUp', 1)""")
                .param(topUp.organization()).param(sequence).param(now).param(topUp.amount()).param(topUp.currency())
                .param(after.creditLimit()).param(after.wallet()).param(after.topUp()).param(after.creditBalance())
                .param(topUp.transactionId()).param(topUp.organization().contains("BRN") ? BRANCH : AGENT).param(userId)
                .param(now).param(userId)
                .update();
    }
}
