package com.odeysys.common.error.legacy;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.List;

/**
 * Error body of the legacy {@code com.tt.exception.ErrorHandlingControllerAdvice} ({@code ExcDto}):
 * {@code {"code":400,"message":"...","requestId":"<uuid>"}}. Endpoints ported from code that threw
 * {@code BadRequestExc}/{@code GenericExc} must keep it, because the frontend reads {@code message} from it.
 */
@JsonPropertyOrder({"code", "message", "requestId", "errorMessages"})
public record LegacyExcDto(
        int code,
        String message,
        String requestId,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> errorMessages) {
}
