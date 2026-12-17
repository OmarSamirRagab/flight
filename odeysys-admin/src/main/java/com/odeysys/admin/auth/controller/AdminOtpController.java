package com.odeysys.admin.auth.controller;

import com.odeysys.admin.auth.service.AdminLoginService;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.otp.dto.OtpVerify;
import com.odeysys.common.otp.dto.ResendOtpRequest;
import com.odeysys.common.otp.dto.SendOtpRequest;
import com.odeysys.common.otp.service.OtpService;
import com.odeysys.common.security.SessionAttributes;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Second admin login step for untrusted devices; same paths and bodies as legacy admin {@code OtpControllerV2}
 * (which behaves like the portal one). Difference from legacy: each call must come from the session that passed the
 * password ({@link SessionAttributes#OTP_PENDING_USER_ID}); otherwise it is refused like a wrong signature.
 */
@Slf4j
@RestController
@RequestMapping("/Admin2/otp")
@RequiredArgsConstructor
public class AdminOtpController {

    static final String NULL_FINGER_PRINT = "NULL Finger Print";
    static final String INVALID_CREDENTIALS = "ERROR 1401: Invalid credentials";

    private final OtpService otpService;
    private final AdminLoginService loginService;

    @PostMapping("/send")
    public OtpVerify send(@RequestBody @Valid SendOtpRequest request, HttpServletRequest httpRequest) {
        requirePendingUser(httpRequest, request.userID());
        String message;
        try {
            message = otpService.send(request.userID(), request.signature(), request.otpChannel());
        } catch (RuntimeException e) {
            log.error("[AdminOtpController][send] user {}", request.userID(), e);
            throw LegacyApiException.serverError("Failed to send OTP " + e);
        }
        if (message.contains("ERROR") || message.contains("Exceeded")) {
            throw LegacyApiException.badRequest(message);
        }
        return OtpVerify.sent(request, otpService.otpLength());
    }

    /** Success: the user is logged in and the body is empty (legacy returned 200 with no body). */
    @PostMapping("/verify")
    public ResponseEntity<OtpVerify> verify(@RequestBody @Valid OtpVerify request, HttpServletRequest httpRequest) {
        requirePendingUser(httpRequest, request.userID());
        String fingerprint = request.userDeviceFingerPrint() == null ? NULL_FINGER_PRINT : request.userDeviceFingerPrint();
        OtpService.VerifyResult result;
        try {
            result = otpService.verify(request.userID(), request.otp(), fingerprint);
        } catch (RuntimeException e) {
            log.error("[AdminOtpController][verify] user {}", request.userID(), e);
            throw LegacyApiException.serverError("Error verifying OTP");
        }
        if (result.success()) {
            loginService.completeOtpLogin(request.userID(), httpRequest);
            return ResponseEntity.ok().build();
        }
        return ResponseEntity.ok(request.withState(null, result.locked(), result.resendExceeded(),
                otpService.otpLength()));
    }

    @PostMapping("/resend")
    public ResponseEntity<ResendOtpRequest> resend(@RequestBody @Valid ResendOtpRequest request,
                                                   HttpServletRequest httpRequest) {
        requirePendingUser(httpRequest, request.userID());
        ResendOtpRequest body = request.userDeviceFingerPrint() == null
                ? new ResendOtpRequest(request.userID(), NULL_FINGER_PRINT, request.signature(), request.isLocked(),
                request.isExceededResend(), request.otpChannel())
                : request;
        OtpService.ResendResult result;
        try {
            result = otpService.resend(request.userID(), request.otpChannel());
        } catch (RuntimeException e) {
            log.error("[AdminOtpController][resend] user {}", request.userID(), e);
            throw LegacyApiException.serverError("Failed to resend OTP");
        }
        ResendOtpRequest answered = body.withState(result.locked(), result.resendExceeded());
        boolean refused = !result.sent() && (result.locked() || result.resendExceeded());
        return result.sent() || refused ? ResponseEntity.ok(answered) : ResponseEntity.badRequest().body(answered);
    }

    private static void requirePendingUser(HttpServletRequest httpRequest, Integer userId) {
        HttpSession session = httpRequest.getSession(false);
        Object pending = session == null ? null : session.getAttribute(SessionAttributes.OTP_PENDING_USER_ID);
        if (pending == null || !pending.equals(userId)) {
            throw LegacyApiException.badRequest(INVALID_CREDENTIALS);
        }
    }
}
