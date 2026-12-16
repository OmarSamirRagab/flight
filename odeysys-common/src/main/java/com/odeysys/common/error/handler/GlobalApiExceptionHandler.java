package com.odeysys.common.error.handler;

import com.odeysys.common.error.api.ApiError;
import com.odeysys.common.error.api.CommonErrorCode;
import com.odeysys.common.error.api.ErrorDetail;
import com.odeysys.common.error.exception.AppException;
import com.odeysys.common.error.exception.BookingFailedException;
import com.odeysys.common.json.StrictIntegerDeserializer;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.BindingResult;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import tools.jackson.databind.exc.MismatchedInputException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns exceptions into {@link ApiError} JSON. Port of legacy {@code com.tt.core.error.handler.GlobalApiExceptionHandler}
 * (same statuses and messages). Feature-specific legacy error formats are kept by their own, higher-precedence
 * advice in the app module, so this one stays the fallback.
 */
@Slf4j
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
public class GlobalApiExceptionHandler {

    public static final String REQUEST_VALIDATION_FAILED = "Request validation failed";
    public static final String UNSUPPORTED_MEDIA_TYPE = "Unsupported media type";
    public static final String MALFORMED_OR_UNREADABLE_REQUEST_BODY = "Malformed or unreadable request body";

    private final ApiErrorFactory errorFactory = new ApiErrorFactory();

    @ExceptionHandler(AppException.class)
    public ResponseEntity<ApiError> handleAppException(AppException exception, HttpServletRequest request) {
        if (exception.getHttpStatus() >= 500) {
            log.error("[GlobalApiExceptionHandler][handleAppException] {}", request.getRequestURI(), exception);
        }
        return respond(errorFactory.from(exception, request));
    }

    /**
     * A failed booking: the {@link ApiError} body plus {@code orderId} and {@code bookingRef} at the top level. The
     * frontend (ndc-web-channel {@code err.error.orderId}) opens the order from the top-level ids, as the legacy
     * {@code ErrorBookingResponse} {@code {message, orderId, bookingRef}} sent them; legacy master since CR-12 sends
     * them in {@code data}, which is kept too, so both readers work.
     */
    @ExceptionHandler(BookingFailedException.class)
    public ResponseEntity<Map<String, Object>> handleBookingFailed(BookingFailedException exception,
                                                                   HttpServletRequest request) {
        log.warn("[GlobalApiExceptionHandler][handleBookingFailed] {} order={} booking={}", exception.getMessage(),
                exception.getData() == null ? null : exception.getData().orderId(),
                exception.getData() == null ? null : exception.getData().bookingRef());
        ApiError error = errorFactory.from(exception, request);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", error.status());
        body.put("error", error.error());
        body.put("message", error.message());
        putIfNotNull(body, "path", error.path());
        putIfNotNull(body, "traceId", error.traceId());
        if (exception.getData() != null) {
            putIfNotNull(body, "orderId", exception.getData().orderId());
            putIfNotNull(body, "bookingRef", exception.getData().bookingRef());
            body.put("data", exception.getData());
        }
        return ResponseEntity.status(error.status()).contentType(MediaType.APPLICATION_JSON).body(body);
    }

    private static void putIfNotNull(Map<String, Object> body, String key, Object value) {
        if (value != null) {
            body.put(key, value);
        }
    }

    /** Also covers MethodArgumentNotValidException (a subclass since Spring 6). */
    @ExceptionHandler(BindException.class)
    public ResponseEntity<ApiError> handleBind(BindException exception, HttpServletRequest request) {
        return bindingFailure(exception.getBindingResult(), request);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiError> handleConstraintViolation(ConstraintViolationException exception,
                                                              HttpServletRequest request) {
        // Legacy behaviour: a constraint violation outside request binding is a server-side bug -> 500.
        log.error("[GlobalApiExceptionHandler][handleConstraintViolation] {}", request.getRequestURI(), exception);
        return respond(errorFactory.of(CommonErrorCode.INTERNAL_ERROR,
                ApiErrorFactory.GENERIC_SERVER_MESSAGE, request, null));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> handleUnreadableBody(HttpMessageNotReadableException exception,
                                                         HttpServletRequest request) {
        if (exception.getCause() instanceof MismatchedInputException mismatch
                && StrictIntegerDeserializer.WHOLE_NUMBER_REQUIRED.equals(mismatch.getOriginalMessage())) {
            List<ErrorDetail> details = List.of(ErrorDetail.of(
                    StrictIntegerDeserializer.fieldPath(mismatch), "WholeNumber",
                    StrictIntegerDeserializer.WHOLE_NUMBER_REQUIRED));
            return respond(errorFactory.of(CommonErrorCode.BAD_REQUEST, REQUEST_VALIDATION_FAILED, request, details));
        }
        return badRequest(MALFORMED_OR_UNREADABLE_REQUEST_BODY, request);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiError> handleMissingParameter(MissingServletRequestParameterException exception,
                                                           HttpServletRequest request) {
        return badRequest("Missing required parameter '" + exception.getParameterName() + "'", request);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError> handleTypeMismatch(MethodArgumentTypeMismatchException exception,
                                                       HttpServletRequest request) {
        return badRequest("Invalid value for parameter '" + exception.getName() + "'", request);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiError> handleMethodNotSupported(HttpRequestMethodNotSupportedException exception,
                                                             HttpServletRequest request) {
        return respond(errorFactory.of(CommonErrorCode.METHOD_NOT_ALLOWED,
                "Request method '" + exception.getMethod() + "' is not supported", request, null));
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiError> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException exception,
                                                                HttpServletRequest request) {
        return respond(errorFactory.of(CommonErrorCode.UNSUPPORTED_MEDIA_TYPE, UNSUPPORTED_MEDIA_TYPE, request, null));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiError> handleNotFound(NoResourceFoundException exception, HttpServletRequest request) {
        return respond(errorFactory.of(CommonErrorCode.NOT_FOUND, "No endpoint " + request.getRequestURI(),
                request, null));
    }

    private ResponseEntity<ApiError> bindingFailure(BindingResult bindingResult, HttpServletRequest request) {
        List<ErrorDetail> details = bindingResult.getFieldErrors().stream()
                .map(error -> ErrorDetail.of(error.getField(), error.getCode(), error.getDefaultMessage()))
                .toList();
        return respond(errorFactory.of(CommonErrorCode.BAD_REQUEST, REQUEST_VALIDATION_FAILED, request, details));
    }

    private ResponseEntity<ApiError> badRequest(String message, HttpServletRequest request) {
        return respond(errorFactory.of(CommonErrorCode.BAD_REQUEST, message, request, null));
    }

    private static ResponseEntity<ApiError> respond(ApiError error) {
        return ResponseEntity.status(error.status()).contentType(MediaType.APPLICATION_JSON).body(error);
    }
}
