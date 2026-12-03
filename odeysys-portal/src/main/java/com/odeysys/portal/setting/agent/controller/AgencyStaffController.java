package com.odeysys.portal.setting.agent.controller;

import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.setting.agent.dto.StaffMember;
import com.odeysys.portal.setting.agent.service.AgencyStaffService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * {@code GET /v2/agents?userId}: the agency's admins and agents, for "booked by" filters. Port of legacy
 * {@code CommonControllerV2}: a plain agent sees only themself. Fixed against legacy: {@code userId} must belong to
 * the caller's agency (legacy listed any agency's staff for any id).
 */
@RestController
@RequiredArgsConstructor
public class AgencyStaffController {

    private final AgencyStaffService service;

    @GetMapping("/v2/agents")
    public List<StaffMember> agents(@AuthenticationPrincipal PortalSessionUser user, @RequestParam Integer userId) {
        return service.agents(user, userId);
    }
}
