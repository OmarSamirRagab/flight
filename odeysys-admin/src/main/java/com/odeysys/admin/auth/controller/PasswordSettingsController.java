package com.odeysys.admin.auth.controller;

import com.odeysys.admin.auth.service.AdminPasswordService;
import com.odeysys.common.security.password.PasswordSettings;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Legacy admin {@code GET /settings/password} (public): password length rules for the frontend's forms. */
@RestController
@RequiredArgsConstructor
public class PasswordSettingsController {

    private final AdminPasswordService passwordService;

    @GetMapping("/settings/password")
    public PasswordSettings passwordSettings() {
        return passwordService.settings();
    }
}
