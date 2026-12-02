package com.odeysys.portal.auth.password;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** Bodies of the password endpoints; field names and order as the legacy DTOs. */
public final class PasswordDtos {

    private PasswordDtos() {
    }

    /** Legacy {@code ResponseMessageDto}. */
    public record MessageResponse(String message) {
    }

    /** Legacy {@code ForgetPasswordRequestDto}: agencyCode and userId are the Base64 values from the e-mail link. */
    public record ForgetPasswordRequest(String agencyCode, String token, String userId, String message) {
    }

    /** Legacy {@code ForgetPasswordResponseDto}; nulls are written. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"agencyCode", "token", "userId", "message"})
    public record ForgetPasswordResponse(String agencyCode, String token, String userId, String message) {

        static ForgetPasswordResponse failed(String message) {
            return new ForgetPasswordResponse(null, null, null, message);
        }
    }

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

    /** Legacy {@code ChangeExpiredPasswordModel}; only {@code newPassword} is used. */
    public record ChangeExpiredPasswordRequest(String newPassword, String userId, String oldPassword,
                                               String confNewPassword, String agencyCode, String token) {

        @Override
        public String toString() {
            return "ChangeExpiredPasswordRequest[]";
        }
    }

    /** Legacy {@code ResetPasswordResponse}. */
    @JsonPropertyOrder({"success", "message"})
    public record ResetPasswordResponse(boolean success, String message) {
    }

    /** Legacy {@code PasswordSettings} ({@code GET /settings/password}). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonPropertyOrder({"minLength", "maxLength"})
    public record PasswordSettings(Integer minLength, Integer maxLength) {
    }
}
