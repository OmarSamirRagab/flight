package com.odeysys.portal.auth.dto;

/** Legacy {@code ForgetPasswordRequestDto}: agencyCode and userId are the Base64 values from the e-mail link. */
public record ForgetPasswordRequest(String agencyCode, String token, String userId, String message) {
}
