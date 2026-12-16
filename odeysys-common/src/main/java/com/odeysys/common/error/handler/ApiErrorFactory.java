package com.odeysys.common.error.handler;

import com.odeysys.common.error.api.ApiError;
import com.odeysys.common.error.api.ErrorCode;
import com.odeysys.common.error.api.ErrorDetail;
import com.odeysys.common.error.exception.AppException;
import com.odeysys.common.web.CorrelationIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;

import java.util.List;

/** Builds {@link ApiError} bodies; 5xx responses never leak the exception message, only the trace id. */
public class ApiErrorFactory {

    static final String GENERIC_SERVER_MESSAGE =
            "An unexpected error occurred. Please contact support and quote the trace id.";

    public ApiError from(AppException exception, HttpServletRequest request) {
        int status = exception.getHttpStatus();
        boolean serverError = status >= 500;
        return build(status, exception.getCode(), request,
                serverError ? GENERIC_SERVER_MESSAGE : exception.getMessage(),
                serverError ? null : exception.getDetails(), serverError ? null : exception.getData());
    }

    public ApiError of(ErrorCode code, String message, HttpServletRequest request, List<ErrorDetail> details) {
        return build(code.httpStatus(), code, request, message, details, null);
    }

    private ApiError build(int status, ErrorCode code, HttpServletRequest request, String message,
                           List<ErrorDetail> details, Object data) {
        return new ApiError(status, code.code(), message,
                request != null ? request.getRequestURI() : null,
                MDC.get(CorrelationIdFilter.MDC_KEY),
                details, data);
    }
}
