package com.odeysys.common.error.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.List;

/**
 * REST error body. Same JSON as legacy {@code com.tt.core.error.api.ApiError}:
 * {@code {"status","error","message","path","traceId","details"}}, nulls and an empty details list omitted.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"status", "error", "message", "path", "traceId", "details"})
public record ApiError(
        int status,
        String error,
        String message,
        String path,
        String traceId,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) List<ErrorDetail> details) {

    public ApiError {
        details = details == null ? List.of() : List.copyOf(details);
    }
}
