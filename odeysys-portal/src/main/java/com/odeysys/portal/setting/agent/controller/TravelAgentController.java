package com.odeysys.portal.setting.agent.controller;

import com.odeysys.common.web.PaginatedResponse;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.setting.agent.dto.AgentRequest;
import com.odeysys.portal.setting.agent.dto.AgentResponse;
import com.odeysys.portal.setting.agent.dto.AgentRow;
import com.odeysys.portal.setting.agent.dto.StatusRequest;
import com.odeysys.portal.setting.agent.service.TravelAgentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Agency staff; same paths as legacy {@code TravelAgentControllerV2} ({@code /v2/setting/travel_agent/}; the
 * trailing slash of the list URL is stripped by the trailing-slash filter).
 */
@RestController
@RequestMapping("/v2/setting/travel_agent")
@RequiredArgsConstructor
public class TravelAgentController {

    private final TravelAgentService service;

    @GetMapping
    public PaginatedResponse<AgentRow> list(@AuthenticationPrincipal PortalSessionUser user,
                                            @RequestParam(required = false) String name,
                                            @RequestParam(required = false) String phone,
                                            @RequestParam(required = false) String email,
                                            @RequestParam(required = false) Integer page,
                                            @RequestParam(required = false) Integer size) {
        return service.list(user, name, phone, email, page, size);
    }

    @GetMapping("/email-exists")
    public boolean emailExists(@AuthenticationPrincipal PortalSessionUser user, @RequestParam String email,
                               @RequestParam(required = false) Integer id) {
        return service.emailExists(user, email, id);
    }

    @GetMapping("/{id}")
    public AgentResponse get(@AuthenticationPrincipal PortalSessionUser user, @PathVariable Integer id) {
        return service.get(user, id);
    }

    @PostMapping
    public ResponseEntity<Void> create(@AuthenticationPrincipal PortalSessionUser user,
                                       @RequestBody @Valid AgentRequest request) {
        service.create(user, request);
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    @PatchMapping("/{id}")
    public ResponseEntity<Void> update(@AuthenticationPrincipal PortalSessionUser user, @PathVariable Integer id,
                                       @RequestBody @Valid AgentRequest request) {
        service.update(user, id, request);
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/{id}/status")
    public ResponseEntity<Void> changeStatus(@AuthenticationPrincipal PortalSessionUser user, @PathVariable Integer id,
                                             @RequestBody StatusRequest request) {
        service.changeStatus(user, id, request.status());
        return ResponseEntity.noContent().build();
    }
}
