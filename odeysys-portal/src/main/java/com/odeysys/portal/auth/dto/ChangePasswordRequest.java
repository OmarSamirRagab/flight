package com.odeysys.portal.auth.dto;

/**
 * Legacy portal {@code ChangePasswordModel}, used by resetPasswordDetails and change-password. {@code confNewPassword}
 * is accepted but, as in legacy, not compared (the frontend checks it).
 */
public record ChangePasswordRequest(String oldPassword, String newPassword, String userId, String confNewPassword,
                                    String agencyCode, String token) {

    @Override
    public String toString() {
        return "ChangePasswordRequest[userId=" + userId + ", agencyCode=" + agencyCode + "]";
    }
}
