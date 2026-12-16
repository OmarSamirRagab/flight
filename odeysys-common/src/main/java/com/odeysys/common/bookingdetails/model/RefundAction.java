package com.odeysys.common.bookingdetails.model;

/** {@code AUTOMATIC_REFUND_REQUESTS.ACTION_TYPE}, also the {@code RULE_SUB_TYPE} of the charge rule. */
public enum RefundAction {

    REFUND(0, "-REFN"), VOID(1, "-VOID");

    private final int code;
    private final String idSuffix;

    RefundAction(int code, String idSuffix) {
        this.code = code;
        this.idSuffix = idSuffix;
    }

    public int code() {
        return code;
    }

    /** Middle part of the request id, after the booking-reference prefix. */
    public String idSuffix() {
        return idSuffix;
    }
}
