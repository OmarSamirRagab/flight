package com.odeysys.admin.auth.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.odeysys.common.otp.service.OtpService.AvailableChannel;

import java.util.Set;

/**
 * Same JSON as legacy {@code com.tt.nc.login.dto.LoginResponseDto} as the admin login fills it (field order, nulls
 * omitted, {@code otpLength} always present). Two shapes:
 * <ul>
 *   <li>logged in: {@code {"viewForm":"redirect:/Dashboard/dashboard","otpLength":0,"sessionId":"..."}}</li>
 *   <li>OTP needed: {@code {"viewForm":"otpChannel","otpLength":0,"sessionId":"...","signature":"...","userId":1,
 *       "availableChannels":[...],"phoneNumberValid":true}}</li>
 * </ul>
 * The frontend only reads {@code signature}, {@code availableChannels} and {@code sessionId}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"otpVerifyDTO", "viewForm", "otpLength", "maskPhoneNumber", "sessionId", "signature", "userId",
        "availableChannels", "phoneNumberValid"})
public record AdminLoginResponse(
        @JsonProperty("otpVerifyDTO") Object otpVerifyDTO,
        String viewForm,
        int otpLength,
        String maskPhoneNumber,
        String sessionId,
        String signature,
        Integer userId,
        Set<AvailableChannel> availableChannels,
        Boolean phoneNumberValid) {

    /**
     * Legacy answered {@code "redirect:" + <path of the user's first menu tab>}; for the roles in use that is the
     * Dashboard tab. The frontend does not read it.
     */
    public static final String DASHBOARD_VIEW = "redirect:/Dashboard/dashboard";
    /** Legacy {@code LoginService.OTP_CHANNEL_JSP}. */
    public static final String OTP_CHANNEL_VIEW = "otpChannel";

    public static AdminLoginResponse loggedIn(String sessionId) {
        return new AdminLoginResponse(null, DASHBOARD_VIEW, 0, null, sessionId, null, null, null, null);
    }

    public static AdminLoginResponse otpRequired(String sessionId, String signature, int userId,
                                                 Set<AvailableChannel> channels, boolean phoneNumberValid) {
        return new AdminLoginResponse(null, OTP_CHANNEL_VIEW, 0, null, sessionId, signature, userId, channels,
                phoneNumberValid);
    }
}
