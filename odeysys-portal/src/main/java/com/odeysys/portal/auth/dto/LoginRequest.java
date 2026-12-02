package com.odeysys.portal.auth.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

/**
 * Body of {@code POST /v2/auth/loginAction}; same fields as legacy {@code LoginRequestDto}.
 * {@code remember} is accepted but unused, as in legacy.
 */
public record LoginRequest(
        @NotNull @NotEmpty String email,
        @NotNull @NotEmpty String password,
        @NotNull @NotEmpty String agencyCode,
        String userDeviceFingerPrint,
        boolean remember) {

    /** Never log the password. */
    @Override
    public String toString() {
        return "LoginRequest[email=" + email + ", agencyCode=" + agencyCode + "]";
    }
}
