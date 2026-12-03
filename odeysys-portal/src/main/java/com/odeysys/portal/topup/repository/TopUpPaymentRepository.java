package com.odeysys.portal.topup.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.Optional;

/** SQL of the top-up payments besides the ledger: Fawry payment records, payment options and the agency contact. */
@Repository
@RequiredArgsConstructor
public class TopUpPaymentRepository {

    private final JdbcClient jdbc;

    /** A Fawry payment request with its Fawry reference. */
    public record FawryPayment(long id, int userId, String agencyCode, String transactionId, String tpRefNo,
                               double amount, String status, String reference) {
    }

    /** Returns the generated {@code ONLINE_PAYMENT_DETAILS} key. */
    public Number insertFawryOnlinePayment(String merchantRef, Integer userId, String agencyCode, String transactionId,
                                           String tpRefNo, String orderId, double amount, String currency,
                                           Timestamp now) {
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO ONLINE_PAYMENT_DETAILS
                            (UUID, CREATED_BY, ORGANIZATION_ID, TRABSACTION_ID, TP_REF_NO, ORDER_ID, AMOUNT, CURRENCY,
                             PAYMENT_ACTION, PAYMENT_GATEWAY, PAYMENT_STATUS, CREATION_TIME, LAST_MOD_TIME)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'TOP_UP', 'FAWRY', 'PAYMENT_PENDING', ?, ?)""")
                .params(merchantRef, userId, agencyCode, transactionId, tpRefNo, orderId, amount, currency, now, now)
                .update(key, "ID");
        return key.getKey();
    }

    public void insertFawryReference(long onlinePaymentId, String referenceNumber) {
        jdbc.sql("INSERT INTO FAWRY_PAYMENT_DETAILS (ONLINE_PAYMENT_DETAILS_ID, REFERENCE_NUMBER) VALUES (?, ?)")
                .params(onlinePaymentId, referenceNumber).update();
    }

    /** The advance-credit row of a Fawry top-up, written at request time with status 6 (payment pending). */
    public void insertFawryAdvanceCredit(String tpRefNo, String agencyCode, double amount, Timestamp now,
                                         String createdBy, String referenceNumber) {
        jdbc.sql("""
                        INSERT INTO ODEYSYS_AGENCY_ADVANCE_CREDIT
                            (RECEIPT_NO, CUSTOMER_CODE, AMOUNT, CREATION_DATE, CREATED_BY, REVERSE_AMOUNT, PAYMENT_MODE,
                             BANK_REF_NO, PAYMENT_TYPE, ODEYSYS_STATUS, VERIFIED, SYNC_WITH_NTT_STATUS)
                        VALUES (?, ?, ?, ?, ?, 0, 'A', ?, 'Fawry', 6, 'P', 0)""")
                .params(tpRefNo, agencyCode, amount, now, createdBy, referenceNumber)
                .update();
    }

    public Optional<FawryPayment> findFawryPayment(String merchantRefNumber) {
        return jdbc.sql("""
                        SELECT o.ID, o.CREATED_BY, o.ORGANIZATION_ID, o.TRABSACTION_ID, o.TP_REF_NO, o.AMOUNT,
                               o.PAYMENT_STATUS, f.REFERENCE_NUMBER
                        FROM ONLINE_PAYMENT_DETAILS o JOIN FAWRY_PAYMENT_DETAILS f ON f.ONLINE_PAYMENT_DETAILS_ID = o.ID
                        WHERE o.UUID = ?""")
                .param(merchantRefNumber)
                .query((rs, i) -> new FawryPayment(rs.getLong(1), rs.getInt(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getDouble(6), rs.getString(7), rs.getString(8)))
                .optional();
    }

    /** The Fawry advance credit becomes ready for approval (status 0). */
    public void releaseFawryAdvanceCredit(String tpRefNo) {
        jdbc.sql("UPDATE ODEYSYS_AGENCY_ADVANCE_CREDIT SET ODEYSYS_STATUS = 0 WHERE RECEIPT_NO = ? AND PAYMENT_TYPE = 'Fawry'")
                .param(tpRefNo).update();
    }

    public void markOnlinePaymentPaid(Timestamp now, long id) {
        jdbc.sql("UPDATE ONLINE_PAYMENT_DETAILS SET PAYMENT_STATUS = 'PAID', LAST_MOD_TIME = ? WHERE ID = ?")
                .params(now, id).update();
    }

    /** Payment options of the agency for this mode limited to bookings (USAGE_SCOPE 1). */
    public Integer countBookingOnlyOptions(String agencyCode, int paymentMode) {
        return jdbc.sql("""
                        SELECT COUNT(*) FROM TT_ORG_PAYMENT_OPTION WHERE ORGANIZATION_ID = ? AND PAYMENT_OPTION = ?
                          AND USAGE_SCOPE = 1""")
                .params(agencyCode, paymentMode).query(Integer.class).single();
    }

    /** First contact e-mail of the agency; null when none. */
    public String findAgencyContactEmail(String agencyCode) {
        return jdbc.sql("SELECT EMAIL FROM TT_ORG_CONTACTS WHERE ORGANIZATION_ID = ? AND EMAIL IS NOT NULL LIMIT 1")
                .param(agencyCode).query(String.class).optional().orElse(null);
    }
}
