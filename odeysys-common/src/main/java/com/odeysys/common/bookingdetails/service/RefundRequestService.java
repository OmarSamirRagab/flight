package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.model.RefundAction;
import com.odeysys.common.bookingdetails.model.RefundAmounts.Share;
import com.odeysys.common.bookingdetails.model.RefundRequest;
import com.odeysys.common.bookingdetails.repository.RefundRequestRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Saves void and refund requests with their passengers, each call in its own transaction. */
@Slf4j
@Service
@RequiredArgsConstructor
public class RefundRequestService {

    /** {@code NDCAuditActionType}. */
    private static final int AUDIT_VOID = 8;
    private static final int AUDIT_REFUND = 9;
    private static final String VOIDED = "User %s Voided Passengers %s on ticket booking with Bref: %s";
    private static final String REFUNDED = "User %s Refunded Passengers %s on ticket booking with Bref: %s";
    private static final String REFUND_PENDING =
            "User %s requested refund for Passengers %s on ticket booking with Bref: %s - Pending Review";

    private final RefundRequestRepository repository;
    private final JsonMapper jsonMapper;

    @Transactional
    public int save(RefundRequest request) {
        return insert(request);
    }

    /**
     * Leaves the request to an admin because {@link #save} failed. When that save was committed after all (its answer
     * was lost), the saved one is changed, so the admin never sees the same void or refund twice.
     */
    @Transactional
    public int saveFailed(RefundRequest failed) {
        Integer id = repository.findId(failed.refundId()).orElse(null);
        if (id == null) {
            return insert(failed);
        }
        Timestamp now = new Timestamp(System.currentTimeMillis());
        if (!repository.moveStatus(id, RefundRequest.INITIATED, RefundRequest.SYSTEM_FAILED, failed.remarks(), now)) {
            repository.moveStatus(id, RefundRequest.PENDING_APPROVAL, RefundRequest.SYSTEM_FAILED, failed.remarks(),
                    now);
        }
        return id;
    }

    /**
     * After a failed credit: an admin completes the request, unless the credit was committed after all.
     *
     * @return the request's status now
     */
    @Transactional
    public int creditFailed(int requestId, String remarks) {
        return repository.moveStatus(requestId, RefundRequest.INITIATED, RefundRequest.SYSTEM_FAILED, remarks,
                new Timestamp(System.currentTimeMillis())) ? RefundRequest.SYSTEM_FAILED
                : repository.status(requestId);
    }

    private int insert(RefundRequest request) {
        int id = repository.insert(request, new Timestamp(System.currentTimeMillis()));
        for (Share share : request.amounts().shares()) {
            repository.insertPassenger(id, share);
        }
        return id;
    }

    // ---------------------------------------------------------------- audit: never fails the request

    public void auditVoid(String userName, int userId, String bookingRef, List<Integer> passengerNos) {
        audit(AUDIT_VOID, userId, change(bookingRef, passengerNos),
                String.format(VOIDED, userName, passengerNos, bookingRef));
    }

    public void auditRefund(String userName, RefundRequest request, boolean credited) {
        Map<String, String> change = change(request.bookingRef(), request.passengerNos());
        change.put("supplierRefundAmount", request.amounts().gross().toPlainString());
        change.put("cancellationCharge", request.amounts().charge().toPlainString());
        // A void that waits for an admin is audited by the approval, as in legacy.
        if (credited || request.action() == RefundAction.REFUND) {
            audit(AUDIT_REFUND, request.userId(), change, String.format(credited ? REFUNDED : REFUND_PENDING, userName,
                    request.passengerNos(), request.bookingRef()));
        }
    }

    private static Map<String, String> change(String bookingRef, List<Integer> passengerNos) {
        Map<String, String> change = new LinkedHashMap<>();
        change.put("context", "Itinerary");
        change.put("bookingRef", bookingRef);
        change.put("paxIds", passengerNos.toString());
        return change;
    }

    private void audit(int actionType, int userId, Map<String, String> change, String message) {
        try {
            repository.insertAudit(actionType, userId, jsonMapper.writeValueAsString(change), message);
        } catch (RuntimeException e) {
            log.error("[RefundRequestService][audit] not written: {}", message, e);
        }
    }
}
