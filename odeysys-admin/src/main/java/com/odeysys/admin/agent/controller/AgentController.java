package com.odeysys.admin.agent.controller;

import com.odeysys.admin.agent.dto.AgentContact;
import com.odeysys.admin.agent.dto.AgentRow;
import com.odeysys.admin.agent.dto.AgentStatusRequest;
import com.odeysys.admin.agent.repository.AgentRepository.AgentFilter;
import com.odeysys.admin.agent.service.AgentService;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.common.web.PaginatedResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Agents of the agencies; same paths and bodies as legacy {@code AgentInformationV2}. */
@RestController
@RequestMapping("/userManagement2/agent")
@RequiredArgsConstructor
public class AgentController {

    private final AgentService agentService;

    /** Here {@code agentId} is the agency (its group id), as in legacy. */
    @GetMapping
    public PaginatedResponse<AgentRow> search(@AuthenticationPrincipal AdminSessionUser user,
                                              @RequestParam int agentId,
                                              @RequestParam(required = false) String fullName,
                                              @RequestParam(required = false) String phone,
                                              @RequestParam(required = false) String email,
                                              @RequestParam(required = false) Integer page,
                                              @RequestParam(required = false) Integer size) {
        return agentService.search(user, new AgentFilter(agentId, fullName, phone, email), page, size);
    }

    @GetMapping("/{agentId}")
    public AgentContact get(@AuthenticationPrincipal AdminSessionUser user, @PathVariable int agentId) {
        return agentService.get(user, agentId);
    }

    @PatchMapping("/{agentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void update(@AuthenticationPrincipal AdminSessionUser user, @PathVariable int agentId,
                       @RequestBody AgentContact request) {
        agentService.update(user, agentId, request);
    }

    @PatchMapping("/{agentId}/status")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changeStatus(@AuthenticationPrincipal AdminSessionUser user, @PathVariable int agentId,
                             @RequestBody @Valid AgentStatusRequest request) {
        agentService.changeStatus(user, agentId, request.status());
    }
}
