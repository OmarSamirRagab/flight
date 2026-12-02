package com.odeysys.portal.auth.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

/**
 * Bodies of {@code /v2/auth/otp/*}; same fields, order and validation as legacy {@code SendOtpDTO},
 * {@code OtpVerifyDTO} and {@code ResendOtpRequest}. Legacy serialised nulls, so these do too.
 */
public final class OtpDtos {

    private OtpDtos() {
    }

    public record SendOtpRequest(
            @NotNull @Min(1) Integer userID,
            String userDeviceFingerPrint,
            @NotBlank String signature,
            @NotNull @Min(1) Integer otpChannel) {
    }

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
    }

    /** Send answers this shape too (legacy built an OtpVerifyDTO without the code). */
    public static OtpVerify sent(SendOtpRequest request, int otpLength) {
        return new OtpVerify(request.userID(), null, request.userDeviceFingerPrint(), Boolean.FALSE, null, otpLength,
                request.signature(), request.otpChannel());
    }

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
}
