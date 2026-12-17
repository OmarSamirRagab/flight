package com.odeysys.common.otp.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Body of {@code /v2/auth/otp/send} and {@code /Admin2/otp/send}; same fields, order and validation as legacy {@code SendOtpDTO}. Legacy
 * serialised nulls, so this does too.
 */
public record SendOtpRequest(
        @NotNull @Min(1) Integer userID,
        String userDeviceFingerPrint,
        @NotBlank String signature,
        @NotNull @Min(1) Integer otpChannel) {
}
