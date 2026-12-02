package com.odeysys.common.error.legacy;

/**
 * Error answered in the legacy {@link LegacyExcDto} format. Use it only for endpoints whose legacy version threw
 * {@code com.tt.exception.BadRequestExc} (400) or {@code GenericExc} (500); new error handling uses
 * {@link com.odeysys.common.error.exception.AppException}.
 */
public class LegacyApiException extends RuntimeException {

    private final int status;
    private final boolean withRequestId;

    public LegacyApiException(int status, String message) {
        this(status, message, true);
    }

    private LegacyApiException(int status, String message, boolean withRequestId) {
        super(message);
        this.status = status;
        this.withRequestId = withRequestId;
    }

    /** Legacy {@code BusinessConflictExc}: 409 with {@code "requestId":null}. */
    public static LegacyApiException conflict(String message) {
        return new LegacyApiException(409, message, false);
    }

    public boolean hasRequestId() {
        return withRequestId;
    }

    public static LegacyApiException badRequest(String message) {
        return new LegacyApiException(400, message);
    }

    public static LegacyApiException serverError(String message) {
        return new LegacyApiException(500, message);
    }

    public int getStatus() {
        return status;
    }
}
