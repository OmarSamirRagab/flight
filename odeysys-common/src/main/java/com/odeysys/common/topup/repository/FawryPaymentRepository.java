package com.odeysys.common.topup.repository;

import com.odeysys.common.topup.model.FawryPayment;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.Optional;

/** SQL of started Fawry payments and of the advance-credit row they were given at request time. */
@Repository
@RequiredArgsConstructor
public class FawryPaymentRepository {

    private static final String SELECT = """
            SELECT o.ID, o.UUID, o.CREATED_BY, o.ORGANIZATION_ID, o.TRABSACTION_ID, o.TP_REF_NO, o.AMOUNT, o.PAYMENT_STATUS,
                   f.REFERENCE_NUMBER
            FROM ONLINE_PAYMENT_DETAILS o JOIN FAWRY_PAYMENT_DETAILS f ON f.ONLINE_PAYMENT_DETAILS_ID = o.ID
            WHERE o.PAYMENT_GATEWAY = 'FAWRY' AND""";

    private final JdbcClient jdbc;

    public Optional<FawryPayment> findByMerchantReference(String merchantReference) {
        return find(" o.UUID = ?", merchantReference);
    }

    public Optional<FawryPayment> findByTopUp(String tpRefNo) {
        return find(" o.TP_REF_NO = ?", tpRefNo);
    }

    private Optional<FawryPayment> find(String condition, String value) {
        return jdbc.sql(SELECT + condition).param(value)
                .query((rs, i) -> new FawryPayment(rs.getLong(1), rs.getString(2), rs.getInt(3), rs.getString(4), rs.getString(5),
                        rs.getString(6), rs.getDouble(7), rs.getString(8), rs.getString(9)))
                .optional();
    }

    public void markPaid(long id, Timestamp now) {
        jdbc.sql("UPDATE ONLINE_PAYMENT_DETAILS SET PAYMENT_STATUS = 'PAID', LAST_MOD_TIME = ? WHERE ID = ?")
                .params(now, id).update();
    }

    /** The advance credit becomes ready for approval (status 0). */
    public void releaseAdvanceCredit(String tpRefNo) {
        jdbc.sql("UPDATE ODEYSYS_AGENCY_ADVANCE_CREDIT SET ODEYSYS_STATUS = 0 WHERE RECEIPT_NO = ? AND PAYMENT_TYPE = 'Fawry'")
                .param(tpRefNo).update();
    }

    /** Payment pending (6) to expired (7); false when it was not pending. */
    public boolean expireAdvanceCredit(String tpRefNo) {
        return jdbc.sql("""
                        UPDATE ODEYSYS_AGENCY_ADVANCE_CREDIT SET ODEYSYS_STATUS = 7
                        WHERE RECEIPT_NO = ? AND PAYMENT_TYPE = 'Fawry' AND ODEYSYS_STATUS = 6""")
                .param(tpRefNo).update() > 0;
    }
}
