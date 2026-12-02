package com.odeysys.common.error.api;

import com.fasterxml.jackson.annotation.JsonInclude;

/** One field-level problem inside an {@link ApiError}. Same JSON as legacy {@code com.tt.core.error.api.ErrorDetail}. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorDetail(String field, String code, String message) {

    public static ErrorDetail of(String field, String code, String message) {
        return new ErrorDetail(field, code, message);
    }

    public static ErrorDetail message(String message) {
        return new ErrorDetail(null, null, message);
    }
}
