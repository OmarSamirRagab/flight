package com.odeysys.common.otp.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

/**
 * Body of {@code /v2/auth/otp/verify} and {@code /Admin2/otp/verify} (and answer of send); same fields, order and validation as legacy
 * {@code OtpVerifyDTO}. Legacy serialised nulls, so this does too.
 */
@JsonPropertyOrder({"userID", "otp", "userDeviceFingerPrint", "isLocked", "isExceededResend", "otpLength",
        "signature", "otpChannel"})
public record OtpVerify(
        @NotNull @Min(1) Integer userID,
        @NotNull @NotEmpty String otp,
        String userDeviceFingerPrint,
        Boolean isLocked,
        Boolean isExceededResend,
        int otpLength,
        @NotBlank String signature,
        @NotNull @Min(1) Integer otpChannel) {

    public OtpVerify withState(String otpValue, Boolean locked, Boolean exceededResend, int length) {
        return new OtpVerify(userID, otpValue, userDeviceFingerPrint, locked, exceededResend, length, signature,
                otpChannel);
    }

    /** Send answers this shape too (legacy built an OtpVerifyDTO without the code). */
    public static OtpVerify sent(SendOtpRequest request, int otpLength) {
        return new OtpVerify(request.userID(), null, request.userDeviceFingerPrint(), Boolean.FALSE, null, otpLength,
                request.signature(), request.otpChannel());
    }
}
