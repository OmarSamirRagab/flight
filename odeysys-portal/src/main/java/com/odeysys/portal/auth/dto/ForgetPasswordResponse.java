package com.odeysys.portal.auth.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** Legacy {@code ForgetPasswordResponseDto}; nulls are written. */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"agencyCode", "token", "userId", "message"})
public record ForgetPasswordResponse(String agencyCode, String token, String userId, String message) {

    public static ForgetPasswordResponse failed(String message) {
        return new ForgetPasswordResponse(null, null, null, message);
    }
}
