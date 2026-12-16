package com.odeysys.common.bookingdetails.repository;

import com.odeysys.common.bookingdetails.model.RefundAction;
import com.odeysys.common.bookingdetails.model.RefundAmounts;
import com.odeysys.common.bookingdetails.model.RefundRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Writes {@code AUTOMATIC_REFUND_REQUESTS} and {@code AUTOMATIC_REFUND_REQUEST_PAX_DETAILS}. */
@Repository
@RequiredArgsConstructor
public class RefundRequestRepository {

    private final JdbcClient jdbc;

    /** The request row without its passengers; {@code REFUND_ID} is unique. */
    public int insert(RefundRequest request, Timestamp now) {
        RefundAmounts amounts = request.amounts();
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO AUTOMATIC_REFUND_REQUESTS (FB_BOOKING_REF_NO, REFUND_ID, REQUEST_TYPE, ACTION_TYPE,
                            IS_PARTIAL_REFUND, TOTAL_SUPPLIER_PENALTY_AMOUNT, TOTAL_BOOKING_AMOUNT,
                            TOTAL_DISCOUNT_AMOUNT, TOTAL_CANCELLATION_AMOUNT, TOTAL_REFUND_AMOUNT, STATUS, CREATED_BY,
                            CREATION_TIME, LAST_MOD_TIME, APPROVAL_REMARKS)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(request.bookingRef(), request.refundId(), request.automatic() ? 1 : 0,
                        request.action().code(), request.partial(), amounts.penalty(), amounts.booking(),
                        amounts.discount(), amounts.charge(), amounts.refund(), request.status(), request.userId(),
                        now, now, request.remarks())
                .update(key, "AUTO_REFUND_ID");
        Number id = key.getKey();
        if (id == null) {
            throw new IllegalStateException("No generated key");
        }
        return id.intValue();
    }

    public void insertPassenger(int requestId, RefundAmounts.Share share) {
        jdbc.sql("""
                        INSERT INTO AUTOMATIC_REFUND_REQUEST_PAX_DETAILS (PARENT_AUTO_REFUND_ID, PASSENGER_NO,
                            SUPPLIER_PENALTY_AMOUNT, BOOKING_AMOUNT, DISCOUNT_AMOUNT, CANCELLATION_CHARGE_AMOUNT,
                            REFUND_AMOUNT)
                        VALUES (?, ?, ?, ?, ?, ?, ?)""")
                .params(requestId, share.passengerNo(), share.penalty(), share.booking(), share.discount(),
                        share.charge(), share.refund())
                .update();
    }

    public Optional<Integer> findId(String refundId) {
        return jdbc.sql("SELECT AUTO_REFUND_ID FROM AUTOMATIC_REFUND_REQUESTS WHERE REFUND_ID = ?").param(refundId)
                .query(Integer.class).optional();
    }

    public int status(int requestId) {
        return jdbc.sql("SELECT STATUS FROM AUTOMATIC_REFUND_REQUESTS WHERE AUTO_REFUND_ID = ?").param(requestId)
                .query(Integer.class).single();
    }

    /**
     * Moves a request on only from the status it is expected in, so a credited, approved or rejected one never changes.
     *
     * @param remarks null keeps the stored ones
     */
    public boolean moveStatus(int requestId, int from, int to, String remarks, Timestamp now) {
        return jdbc.sql("""
                        UPDATE AUTOMATIC_REFUND_REQUESTS SET STATUS = ?, LAST_MOD_TIME = ?,
                            APPROVAL_REMARKS = COALESCE(?, APPROVAL_REMARKS)
                        WHERE AUTO_REFUND_ID = ? AND STATUS = ?""")
                .params(to, now, remarks, requestId, from).update() == 1;
    }

    /** Legacy {@code FIND_PASSENGERS_WITH_VOID_IN_PROGRESS}: voided at the supplier but not settled yet. */
    public List<Integer> passengersWithVoidInProgress(String bookingRef, Collection<Integer> passengerNos) {
        return jdbc.sql("""
                        SELECT DISTINCT P.PASSENGER_NO FROM AUTOMATIC_REFUND_REQUEST_PAX_DETAILS P
                        JOIN AUTOMATIC_REFUND_REQUESTS R ON R.AUTO_REFUND_ID = P.PARENT_AUTO_REFUND_ID
                        WHERE R.FB_BOOKING_REF_NO = :ref AND R.ACTION_TYPE = :action AND R.STATUS IN (:statuses)
                          AND P.PASSENGER_NO IN (:passengers) ORDER BY P.PASSENGER_NO""")
                .param("ref", bookingRef).param("action", RefundAction.VOID.code())
                .param("statuses", List.of(RefundRequest.INITIATED, RefundRequest.PENDING_APPROVAL,
                        RefundRequest.SYSTEM_FAILED))
                .param("passengers", passengerNos)
                .query(Integer.class).list();
    }

    /** {@code NDC_AUDIT_LOG}, module 14 (itinerary). */
    public void insertAudit(int actionType, int userId, String changes, String message) {
        jdbc.sql("INSERT INTO NDC_AUDIT_LOG (MODULE, ACTION_TYPE, USER_ID, CHANGES, ACTION_MESSAGE) "
                + "VALUES (14, ?, ?, ?, ?)").params(actionType, userId, changes, message).update();
    }
}
