package com.odeysys.portal.auth.controller;

import com.odeysys.portal.auth.service.PasswordChangeService;
import com.odeysys.common.security.password.PasswordSettings;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Legacy non-v2 {@code GET /settings/password} (public): password length rules for the frontend's forms. */
@RestController
@RequiredArgsConstructor
public class PasswordSettingsController {

    private final PasswordChangeService passwordChangeService;

    @GetMapping("/settings/password")
    public PasswordSettings passwordSettings() {
        return passwordChangeService.settings();
    }
}
