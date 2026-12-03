package com.odeysys.portal.setting.account.controller;

import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.setting.account.dto.AgencyDetails;
import com.odeysys.portal.setting.account.dto.Message;
import com.odeysys.portal.setting.account.dto.PassCode;
import com.odeysys.portal.setting.account.dto.SettingsRequest;
import com.odeysys.portal.setting.account.service.AccountSettingsService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Agency account settings; same paths as legacy {@code AccountDetailsController}. */
@RestController
@RequestMapping("/v2/setting")
@RequiredArgsConstructor
public class AccountSettingsController {

    private final AccountSettingsService service;

    @GetMapping("/agency-details")
    public AgencyDetails agencyDetails(@AuthenticationPrincipal PortalSessionUser agent) {
        return service.agencyDetails(agent);
    }

    @PostMapping("/agency-setting-action")
    public Message updateSettings(@AuthenticationPrincipal PortalSessionUser agent,
                                  @RequestBody SettingsRequest request) {
        return service.updateSettings(agent, request);
    }

    @GetMapping("/regenerate-operation-passCode")
    public PassCode regeneratePassCode(@AuthenticationPrincipal PortalSessionUser agent) {
        return service.regeneratePassCode(agent);
    }
}
