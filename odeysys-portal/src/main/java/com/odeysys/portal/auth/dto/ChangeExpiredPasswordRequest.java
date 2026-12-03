package com.odeysys.portal.auth.dto;

/** Legacy {@code ChangeExpiredPasswordModel}; only {@code newPassword} is used. */
public record ChangeExpiredPasswordRequest(String newPassword, String userId, String oldPassword,
                                           String confNewPassword, String agencyCode, String token) {

    @Override
    public String toString() {
        return "ChangeExpiredPasswordRequest[]";
    }
}
