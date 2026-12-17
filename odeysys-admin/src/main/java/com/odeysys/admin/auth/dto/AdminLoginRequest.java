package com.odeysys.admin.auth.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

/**
 * Body of {@code POST /Admin2/loginAction}; same fields and validation as legacy {@code LoginAdminDTO}. Legacy
 * ignored {@code selectedSite} in JSON ({@code @JsonIgnore}), so it is accepted and dropped here too.
 */
@JsonIgnoreProperties("selectedSite")
public record AdminLoginRequest(
        @NotNull @NotEmpty String userName,
        @NotNull @NotEmpty String password,
        String userDeviceFingerPrint) {

    /** Never log the password. */
    @Override
    public String toString() {
        return "AdminLoginRequest[userName=" + userName + "]";
    }
}
