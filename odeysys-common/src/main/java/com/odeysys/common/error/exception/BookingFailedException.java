package com.odeysys.common.error.exception;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.odeysys.common.error.api.CommonErrorCode;

/**
 * A booking attempt that failed after its order was saved: legacy {@code BookingException}, 409 with
 * {@code data {orderId, bookingRef}} so the frontend can open the order.
 */
public class BookingFailedException extends AppException {

    /** Legacy {@code BookingFailureData}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Data(String orderId, String bookingRef) {
    }

    private final transient Data data;

    public BookingFailedException(String message, String orderId, String bookingRef) {
        super(CommonErrorCode.CONFLICT, message);
        this.data = orderId == null && bookingRef == null ? null : new Data(orderId, bookingRef);
    }

    @Override
    public Data getData() {
        return data;
    }
}
