package com.odeysys.common.otp.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Body of {@code /v2/auth/otp/resend} and {@code /Admin2/otp/resend}; same fields, order and validation as legacy {@code ResendOtpRequest}. Legacy
 * serialised nulls, so this does too.
 */
@JsonPropertyOrder({"userID", "userDeviceFingerPrint", "signature", "isLocked", "isExceededResend", "otpChannel"})
public record ResendOtpRequest(
        @NotNull @Min(1) Integer userID,
        String userDeviceFingerPrint,
        @NotBlank String signature,
        Boolean isLocked,
        Boolean isExceededResend,
        @NotNull @Min(1) Integer otpChannel) {

    public ResendOtpRequest withState(boolean locked, boolean exceededResend) {
        return new ResendOtpRequest(userID, userDeviceFingerPrint, signature, locked, exceededResend, otpChannel);
    }
}
