package com.odeysys.portal.topup.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;

/** SQL of the top-up payments besides the ledger: new Fawry payment records, payment options and the agency contact. */
@Repository
@RequiredArgsConstructor
public class TopUpPaymentRepository {

    private final JdbcClient jdbc;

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

    /** First contact e-mail of the agency; null when none. */
    public String findAgencyContactEmail(String agencyCode) {
        return jdbc.sql("SELECT EMAIL FROM TT_ORG_CONTACTS WHERE ORGANIZATION_ID = ? AND EMAIL IS NOT NULL LIMIT 1")
                .param(agencyCode).query(String.class).optional().orElse(null);
    }
}
