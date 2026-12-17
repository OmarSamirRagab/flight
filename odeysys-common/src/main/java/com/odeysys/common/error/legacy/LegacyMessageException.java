package com.odeysys.common.error.legacy;

/**
 * Legacy errors answered as {@code ResponseMessageDto}: only {@code {"message": ...}} with the status (transfer PNR's
 * {@code TransferPnrExceptionHandler}: 409 for its validation and failure exceptions, 401 for {@code NotAuthorizedException}).
 */
public class LegacyMessageException extends RuntimeException {

    private final int status;

    public LegacyMessageException(int status, String message) {
        super(message);
        this.status = status;
    }

    public static LegacyMessageException conflict(String message) {
        return new LegacyMessageException(409, message);
    }

    public int getStatus() {
        return status;
    }
}
