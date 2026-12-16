package com.odeysys.common.error.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.List;

/**
 * REST error body. Same JSON as legacy {@code com.tt.core.error.api.ApiError}:
 * {@code {"status","error","message","path","traceId","details","data"}}, nulls and an empty details list omitted.
 * {@code data} carries the extra values a special case sends (legacy {@code ApiError.data}, e.g. the order a failed
 * booking still made).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"status", "error", "message", "path", "traceId", "details", "data"})
public record ApiError(
        int status,
        String error,
        String message,
        String path,
        String traceId,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) List<ErrorDetail> details,
        Object data) {

    public ApiError {
        details = details == null ? List.of() : List.copyOf(details);
    }
}
