package com.odeysys.admin.auth.dto;

import jakarta.validation.constraints.NotEmpty;

/**
 * Body of {@code POST /Admin2/expirePassword}; same fields as legacy {@code ChangeExpiredPasswordRequestDto}. Only
 * {@code newPassword} is used: legacy overwrote the others from the session (the user and the old password of the
 * login that answered "password expired").
 */
public record ExpiredPasswordRequest(
        @NotEmpty String newPassword,
        String confirmPassword,
        String oldPassword,
        String userId) {

    /** Never log passwords. */
    @Override
    public String toString() {
        return "ExpiredPasswordRequest[]";
    }
}
