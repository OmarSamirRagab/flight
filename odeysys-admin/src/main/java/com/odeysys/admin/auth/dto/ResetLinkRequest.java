package com.odeysys.admin.auth.dto;

/**
 * Body of {@code POST /Admin2/resetPassword} (legacy {@code ResetPasswordDTO}): the {@code uid} (Base64 user id) and
 * {@code token} of the link in the e-mail.
 */
public record ResetLinkRequest(String token, String uid) {
}
