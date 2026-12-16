package com.odeysys.common.error.exception;

import com.odeysys.common.error.api.ErrorCode;
import com.odeysys.common.error.api.ErrorDetail;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * Base for every business error thrown by REST code. {@code GlobalApiExceptionHandler} turns it into an
 * {@link com.odeysys.common.error.api.ApiError} with the code's HTTP status.
 */
public abstract class AppException extends RuntimeException {

    private final ErrorCode code;
    private final List<ErrorDetail> details = new ArrayList<>();

    protected AppException(ErrorCode code, String message) {
        this(code, message, null);
    }

    protected AppException(ErrorCode code, String message, Throwable cause) {
        super(message, cause);
        this.code = Objects.requireNonNull(code, "code must not be null");
    }

    public ErrorCode getCode() {
        return code;
    }

    public int getHttpStatus() {
        return code.httpStatus();
    }

    public AppException addDetails(Collection<ErrorDetail> newDetails) {
        if (newDetails != null) {
            details.addAll(newDetails);
        }
        return this;
    }

    public List<ErrorDetail> getDetails() {
        return List.copyOf(details);
    }

    /** Extra values for the error body's {@code data} (never sent on a 5xx); null for most errors. */
    public Object getData() {
        return null;
    }
}
