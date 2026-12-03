package com.odeysys.portal.setting.markup.controller;

import com.odeysys.common.web.PaginatedResponse;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.setting.markup.dto.AgentMarkup;
import com.odeysys.portal.setting.markup.dto.AirlineMarkup;
import com.odeysys.portal.setting.markup.dto.UpdateRequest;
import com.odeysys.portal.setting.markup.service.MarkupService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Agent airline markups; same paths as legacy {@code FinancialControllerPortalV2}. */
@RestController
@RequestMapping("/v2/settings/financial-markups")
@RequiredArgsConstructor
public class MarkupController {

    private final MarkupService service;

    @GetMapping("/airline-markup/search-all")
    public List<AgentMarkup> searchAll(@AuthenticationPrincipal PortalSessionUser user,
                                       @RequestParam List<Integer> agentIds) {
        return service.searchAll(user, agentIds);
    }

    @GetMapping("/airline-markup/search-each")
    public PaginatedResponse<AirlineMarkup> searchEach(@AuthenticationPrincipal PortalSessionUser user,
                                                       @RequestParam Integer agentId, @RequestParam Integer type,
                                                       @RequestParam(required = false) String name,
                                                       @RequestParam(defaultValue = "1") int page,
                                                       @RequestParam(defaultValue = "10") int size) {
        return service.searchEach(user, agentId, type, name, page, size);
    }

    /** 200 with an empty body, like legacy. */
    @PatchMapping
    public void update(@AuthenticationPrincipal PortalSessionUser user, @RequestBody UpdateRequest request) {
        service.update(user, request);
    }
}
