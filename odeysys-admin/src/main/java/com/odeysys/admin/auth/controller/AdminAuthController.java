package com.odeysys.admin.auth.controller;

import com.odeysys.admin.auth.dto.AdminLoginRequest;
import com.odeysys.admin.auth.dto.AdminLoginResponse;
import com.odeysys.admin.auth.dto.LoggedUserResponse;
import com.odeysys.admin.auth.dto.MenuItem;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.auth.service.AdminLoginService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Admin login, logout, logged-in user and menu rights; same paths and bodies as legacy {@code LoginControllerV2}.
 * The password-recovery endpoints of that controller (checkCredentials, resetPassword, resetPasswordDetails) and
 * the legacy JSP leftovers ({@code /Admin2/{error}}, {@code /userRoles}) are not ported yet.
 */
@RestController
@RequestMapping("/Admin2")
@RequiredArgsConstructor
public class AdminAuthController {

    private final AdminLoginService loginService;

    @PostMapping("/loginAction")
    public AdminLoginResponse loginAction(@RequestBody @Valid AdminLoginRequest request,
                                          HttpServletRequest httpRequest) {
        return loginService.login(request, httpRequest);
    }

    /** Legacy mapped every method ({@code @RequestMapping}); the frontend uses GET. */
    @RequestMapping("/logout")
    public void logout(HttpServletRequest httpRequest) {
        loginService.logout(httpRequest);
    }

    @GetMapping("/userDetails")
    public LoggedUserResponse userDetails(@AuthenticationPrincipal AdminSessionUser user) {
        return loginService.userDetails(user);
    }

    @GetMapping("/userRolePermission")
    public List<MenuItem> userRolePermission(@AuthenticationPrincipal AdminSessionUser user) {
        return loginService.menuPermissions(user);
    }
}
