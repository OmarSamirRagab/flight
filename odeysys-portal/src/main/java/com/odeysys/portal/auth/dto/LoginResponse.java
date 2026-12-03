package com.odeysys.portal.auth.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.odeysys.common.otp.service.OtpService.AvailableChannel;

import java.util.Set;

/**
 * Same JSON as legacy {@code com.tt.nc.login.dto.LoginResponseDto} (field order, nulls omitted, {@code otpLength}
 * always present). Two shapes:
 * <ul>
 *   <li>logged in: {@code {"viewForm":"redirect:/dashboard/dashboardHome","otpLength":0,"sessionId":"..."}}</li>
 *   <li>OTP needed: {@code {"viewForm":"login/otpPortalChannel","otpLength":0,"sessionId":"...","signature":"...",
 *       "userId":1,"availableChannels":[...],"phoneNumberValid":true}}</li>
 * </ul>
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"otpVerifyDTO", "viewForm", "otpLength", "maskPhoneNumber", "sessionId", "signature", "userId",
        "availableChannels", "phoneNumberValid"})
public record LoginResponse(
        @JsonProperty("otpVerifyDTO") Object otpVerifyDTO,
        String viewForm,
        int otpLength,
        String maskPhoneNumber,
        String sessionId,
        String signature,
        Integer userId,
        Set<AvailableChannel> availableChannels,
        Boolean phoneNumberValid) {

    public static final String DASHBOARD_VIEW = "redirect:/dashboard/dashboardHome";
    public static final String OTP_CHANNEL_VIEW = "login/otpPortalChannel";

    public static LoginResponse loggedIn(String sessionId) {
        return new LoginResponse(null, DASHBOARD_VIEW, 0, null, sessionId, null, null, null, null);
    }

    public static LoginResponse otpRequired(String sessionId, String signature, int userId,
                                            Set<AvailableChannel> channels, boolean phoneNumberValid) {
        return new LoginResponse(null, OTP_CHANNEL_VIEW, 0, null, sessionId, signature, userId, channels,
                phoneNumberValid);
    }
}
