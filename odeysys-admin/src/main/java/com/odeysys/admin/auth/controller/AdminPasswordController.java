package com.odeysys.admin.auth.controller;

import com.odeysys.admin.auth.dto.ChangePasswordRequest;
import com.odeysys.admin.auth.dto.ExpiredPasswordRequest;
import com.odeysys.admin.auth.dto.MessageResponse;
import com.odeysys.admin.auth.dto.ResetLinkRequest;
import com.odeysys.admin.auth.dto.ResetLinkResponse;
import com.odeysys.admin.auth.dto.ResetPasswordRequest;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.auth.service.AdminPasswordService;
import com.odeysys.admin.auth.service.AdminPasswordService.ResetRefusedException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Admin password change, expired password and recovery; same paths and bodies as legacy
 * {@code ChangePwdControllerV2}, {@code ChangeExpiredPasswordController} and {@code LoginControllerV2}.
 */
@RestController
@RequestMapping("/Admin2")
@RequiredArgsConstructor
public class AdminPasswordController {

    private final AdminPasswordService passwordService;

    /** Legacy path is {@code /Admin2/changePassword/}; the trailing slash is stripped before mapping. */
    @PostMapping("/changePassword")
    public MessageResponse changePassword(@AuthenticationPrincipal AdminSessionUser user,
                                          @RequestBody @Valid ChangePasswordRequest request,
                                          HttpServletRequest httpRequest) {
        return passwordService.changePassword(user, request, httpRequest.getSession(false));
    }

    @PostMapping("/expirePassword")
    public MessageResponse expirePassword(@RequestBody @Valid ExpiredPasswordRequest request,
                                          HttpServletRequest httpRequest) {
        return passwordService.changeExpiredPassword(httpRequest.getSession(false), request);
    }

    /** Forgot password: mails a reset link; 200 with no body. */
    @GetMapping("/checkCredentials")
    public ResponseEntity<Void> checkCredentials(@RequestParam String userName) {
        passwordService.sendResetLink(userName);
        return ResponseEntity.ok().build();
    }

    /** Validates the link from the e-mail. */
    @PostMapping("/resetPassword")
    public ResetLinkResponse resetPassword(@RequestBody ResetLinkRequest request) {
        return passwordService.checkLink(request);
    }

    /** Sets the new password through the link; a refusal is 400 {@code {"message": ...}} as in legacy. */
    @PostMapping("/resetPasswordDetails")
    public ResponseEntity<MessageResponse> resetPasswordDetails(@RequestBody @Valid ResetPasswordRequest request) {
        try {
            return ResponseEntity.ok(passwordService.resetPassword(request));
        } catch (ResetRefusedException e) {
            return ResponseEntity.badRequest().body(new MessageResponse(e.getMessage()));
        }
    }
}
