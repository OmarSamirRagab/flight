package com.odeysys.admin.auth.dto;

import jakarta.validation.constraints.NotNull;

/**
 * Body of {@code POST /Admin2/resetPasswordDetails}; same fields and validation as legacy
 * {@code ResetPasswordReqDto}. {@code userEncId} is the Base64 user id of the link; {@code userId} is ignored, as in
 * legacy.
 */
public record ResetPasswordRequest(
        @NotNull String newPassword,
        String userId,
        @NotNull String userEncId,
        String token,
        @NotNull String confNewPassword) {

    /** Never log passwords or the token. */
    @Override
    public String toString() {
        return "ResetPasswordRequest[userEncId=" + userEncId + "]";
    }
}
