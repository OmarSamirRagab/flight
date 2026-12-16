package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.model.RefundAction;
import com.odeysys.common.bookingdetails.model.RefundBooking;
import com.odeysys.common.bookingdetails.model.RefundRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Everything after the supplier has voided or refunded: saves the request, then credits it or leaves it to an admin.
 * Whatever fails from here on, the request stays where an admin sees it.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RefundSettlement {

    static final String SAVE_FAILED = "The supplier cancelled the tickets, but the request could not be saved at first.";
    static final String CREDIT_FAILED = "The supplier cancelled the tickets, but the wallet credit failed.";

    private final RefundRequestService requests;
    private final RefundCreditService credits;
    private final RefundBookingService bookings;

    /** Neither the request nor a failed one could be saved: only the log knows the supplier cancelled the tickets. */
    static final class NotRecordedException extends RuntimeException {
        NotRecordedException(Throwable cause) {
            super(cause);
        }
    }

    /** The first save failed; the request waits for an admin as {@link RefundRequest#SYSTEM_FAILED}. */
    static final class LeftToAdminException extends RuntimeException {
        LeftToAdminException(Throwable cause) {
            super(cause);
        }
    }

    /**
     * @param transactionId the booking's payment transaction, may be null
     * @param userName      for the audit
     * @return the request's status: credited, waiting for approval, or failed and left to an admin
     */
    int settle(RefundRequest request, RefundBooking booking, String transactionId, String userName) {
        int id;
        try {
            id = requests.save(request);
        } catch (RuntimeException e) {
            log.error("[RefundSettlement][settle] booking={} request={} not saved, supplier already cancelled",
                    request.bookingRef(), request.refundId(), e);
            leaveToAdmin(request, SAVE_FAILED);
            throw new LeftToAdminException(e);
        }
        if (request.status() != RefundRequest.INITIATED) {
            requests.auditRefund(userName, request, false);
            return request.status();
        }
        try {
            credits.credit(id, request, booking, transactionId);
        } catch (RuntimeException e) {
            log.error("[RefundSettlement][settle] booking={} request={} not credited, supplier already cancelled",
                    request.bookingRef(), request.refundId(), e);
            return creditFailed(id, request);
        }
        requests.auditRefund(userName, request, true);
        markVoided(request);
        return RefundRequest.REFUNDED;
    }

    /** Saves the request for an admin to finish. */
    void leaveToAdmin(RefundRequest request, String reason) {
        try {
            requests.saveFailed(request.failed(reason));
        } catch (RuntimeException e) {
            log.error("[RefundSettlement][leaveToAdmin] NOT RECORDED: {} of booking={} passengers={} refund={} "
                            + "request={}: {}", request.action(), request.bookingRef(), request.passengerNos(),
                    request.amounts().refund(), request.refundId(), reason, e);
            throw new NotRecordedException(e);
        }
    }

    private int creditFailed(int id, RefundRequest request) {
        try {
            return requests.creditFailed(id, CREDIT_FAILED);
        } catch (RuntimeException e) {
            // It stays initiated, which an admin may approve as well.
            log.error("[RefundSettlement][creditFailed] booking={} request={} status not updated",
                    request.bookingRef(), request.refundId(), e);
            return RefundRequest.SYSTEM_FAILED;
        }
    }

    private void markVoided(RefundRequest request) {
        if (request.action() != RefundAction.VOID) {
            return;
        }
        try {
            bookings.markVoided(request.bookingRef(), request.userId());
        } catch (RuntimeException e) {
            log.error("[RefundSettlement][markVoided] booking={} keeps its cancelled status", request.bookingRef(), e);
        }
    }
}
