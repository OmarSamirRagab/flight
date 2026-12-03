package com.odeysys.portal.auth.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** Legacy {@code ResetPasswordResponse}. */
@JsonPropertyOrder({"success", "message"})
public record ResetPasswordResponse(boolean success, String message) {
}
