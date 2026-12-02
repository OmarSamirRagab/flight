package com.odeysys.portal.auth.controller;

import com.odeysys.portal.auth.dto.LoginRequest;
import com.odeysys.portal.auth.dto.LoginResponse;
import com.odeysys.portal.auth.password.ForgotPasswordService;
import com.odeysys.portal.auth.password.PasswordChangeService;
import com.odeysys.portal.auth.password.PasswordDtos.ChangeExpiredPasswordRequest;
import com.odeysys.portal.auth.password.PasswordDtos.ChangePasswordRequest;
import com.odeysys.portal.auth.password.PasswordDtos.ForgetPasswordRequest;
import com.odeysys.portal.auth.password.PasswordDtos.ForgetPasswordResponse;
import com.odeysys.portal.auth.password.PasswordDtos.MessageResponse;
import com.odeysys.portal.auth.password.PasswordDtos.ResetPasswordResponse;
import com.odeysys.portal.auth.service.AgentLoginService;
import com.odeysys.portal.auth.session.PortalSessionUser;
import com.odeysys.portal.registration.RegistrationService;
import com.odeysys.portal.registration.RegistrationService.RegisterRequest;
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

/** Agent authentication and account recovery; same paths and bodies as legacy {@code LoginUserControllerV2}. */
@RestController
@RequestMapping("/v2/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AgentLoginService loginService;
    private final ForgotPasswordService forgotPasswordService;
    private final PasswordChangeService passwordChangeService;
    private final RegistrationService registrationService;

    @PostMapping("/loginAction")
    public LoginResponse loginAction(@RequestBody @Valid LoginRequest request, HttpServletRequest httpRequest) {
        return loginService.login(request, httpRequest);
    }

    @GetMapping("/logout")
    public void logout(HttpServletRequest httpRequest) {
        loginService.logout(httpRequest);
    }

    /** Forgot password: e-mails a reset link. */
    @GetMapping("/checkCredentials")
    public MessageResponse checkCredentials(@RequestParam String agencyCode, @RequestParam String email) {
        return forgotPasswordService.sendResetLink(agencyCode, email);
    }

    /** Validates the link from the e-mail. */
    @PostMapping("/resetPassword")
    public ForgetPasswordResponse resetPassword(@RequestBody ForgetPasswordRequest request) {
        return forgotPasswordService.checkLink(request);
    }

    /** Sets the new password through the link. */
    @PostMapping("/resetPasswordDetails")
    public ResetPasswordResponse resetPasswordDetails(@RequestBody ChangePasswordRequest request) {
        return forgotPasswordService.resetPassword(request);
    }

    /** Agency self-registration; 204 on success, like legacy. */
    @PostMapping("/registerAction")
    public ResponseEntity<Void> registerAction(@RequestBody RegisterRequest request) {
        registrationService.register(request);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/changeExpiredPasswordAction")
    public MessageResponse changeExpiredPassword(@RequestBody ChangeExpiredPasswordRequest request,
                                                 HttpServletRequest httpRequest) {
        return passwordChangeService.changeExpiredPassword(httpRequest.getSession(false), request);
    }

    /** From the settings page; acts on the logged-in agent only. */
    @PostMapping("/change-password")
    public MessageResponse changePassword(@AuthenticationPrincipal PortalSessionUser agent,
                                          @RequestBody ChangePasswordRequest request) {
        return passwordChangeService.changePassword(agent, request);
    }
}
