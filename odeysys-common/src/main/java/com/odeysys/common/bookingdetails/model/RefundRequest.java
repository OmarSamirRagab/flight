package com.odeysys.common.bookingdetails.model;

import java.util.List;

/**
 * A void or refund request as admins see it ({@code AUTOMATIC_REFUND_REQUESTS} and its passengers).
 *
 * @param automatic credited without an admin ({@code REQUEST_TYPE} 1), else under review (0)
 * @param status    one of the constants below
 * @param remarks   shown to the admin, may be null
 */
public record RefundRequest(String refundId, String bookingRef, RefundAction action, boolean automatic,
                            boolean partial, int status, RefundAmounts amounts, int userId, String remarks) {

    /** Saved, the wallet credit follows at once. */
    public static final int INITIATED = 1;
    public static final int REFUNDED = 2;
    /** Booking refund status only: other passengers are not refunded yet. */
    public static final int PARTIALLY_REFUNDED = 5;
    public static final int PENDING_APPROVAL = 6;
    public static final int REJECTED = 7;
    /** The supplier cancelled the tickets but our side did not finish: an admin completes it. */
    public static final int SYSTEM_FAILED = 8;

    /** The same request left to an admin because our side failed. */
    public RefundRequest failed(String reason) {
        return new RefundRequest(refundId, bookingRef, action, false, partial, SYSTEM_FAILED, amounts, userId, reason);
    }

    public List<Integer> passengerNos() {
        return amounts.shares().stream().map(RefundAmounts.Share::passengerNo).toList();
    }
}
