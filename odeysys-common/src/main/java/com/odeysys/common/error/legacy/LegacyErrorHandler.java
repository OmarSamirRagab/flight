package com.odeysys.common.error.legacy;

import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Writes the legacy error formats the existing frontend expects (see {@link LegacyExcDto}). */
@Slf4j
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class LegacyErrorHandler {

    @ExceptionHandler(LegacyApiException.class)
    public ResponseEntity<LegacyExcDto> handleLegacyApiException(LegacyApiException exception) {
        if (exception.getStatus() >= 500) {
            log.error("[LegacyErrorHandler][handleLegacyApiException] {}", exception.getMessage(), exception);
        }
        return ResponseEntity.status(exception.getStatus())
                .contentType(MediaType.APPLICATION_JSON)
                .body(new LegacyExcDto(exception.getStatus(), exception.getMessage(),
                        exception.hasRequestId() ? UUID.randomUUID().toString() : null, null));
    }

    /** Legacy {@code ErrorModel} body; nulls are written. */
    @ExceptionHandler(LegacyErrorModelException.class)
    public ResponseEntity<Map<String, Object>> handleErrorModel(LegacyErrorModelException exception) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("errorCode", exception.getStatus());
        body.put("typeCode", exception.getTypeCode());
        body.put("message", exception.getMessage());
        body.put("technical", null);
        return ResponseEntity.status(exception.getStatus()).contentType(MediaType.APPLICATION_JSON).body(body);
    }

    /** Legacy {@code ResponseMessageDto} body: the message only. */
    @ExceptionHandler(LegacyMessageException.class)
    public ResponseEntity<Map<String, Object>> handleMessage(LegacyMessageException exception) {
        return ResponseEntity.status(exception.getStatus()).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("message", exception.getMessage()));
    }

    /** 401 / 403 with the bare message as text, like legacy AuthenticationException / PasswordExpiredException. */
    @ExceptionHandler(LegacyPlainTextException.class)
    public ResponseEntity<String> handlePlainText(LegacyPlainTextException exception) {
        return ResponseEntity.status(exception.getStatus()).contentType(MediaType.TEXT_PLAIN).body(exception.getMessage());
    }
}
