package com.odeysys.admin.auth.dto;

/**
 * Answer of {@code POST /Admin2/resetPassword}; same fields, order and nulls as legacy {@code ForgetPasswordDto}.
 * {@code message} is "OK" for a valid link; {@code userId} is the decoded user id.
 */
public record ResetLinkResponse(String token, String userId, String message) {

    public static ResetLinkResponse failed(String message) {
        return new ResetLinkResponse(null, null, message);
    }
}
