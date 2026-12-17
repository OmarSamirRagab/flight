package com.odeysys.admin.auth.dto;

import jakarta.validation.constraints.NotEmpty;

/**
 * Body of {@code POST /Admin2/changePassword/}; same fields and validation as legacy {@code ChangePasswordRequestDto}.
 * {@code userId} is still required, but only the logged-in user's password can be changed.
 */
public record ChangePasswordRequest(
        @NotEmpty String oldPassword,
        @NotEmpty String newPassword,
        @NotEmpty String confirmPassword,
        @NotEmpty String userId) {

    /** Never log passwords. */
    @Override
    public String toString() {
        return "ChangePasswordRequest[userId=" + userId + "]";
    }
}
