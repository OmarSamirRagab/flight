package com.odeysys.portal.dashboard.controller;

import com.odeysys.portal.auth.session.PortalSessionUser;
import com.odeysys.portal.dashboard.dto.DashboardDtos.FlightReportResponse;
import com.odeysys.portal.dashboard.dto.DashboardDtos.KnowledgeBaseItem;
import com.odeysys.portal.dashboard.dto.DashboardDtos.MessageResponse;
import com.odeysys.portal.dashboard.dto.DashboardDtos.TaskRequest;
import com.odeysys.portal.dashboard.dto.DashboardDtos.TaskResponse;
import com.odeysys.portal.dashboard.dto.DashboardDtos.WalletResponse;
import com.odeysys.portal.dashboard.dto.LoggedUserResponse;
import com.odeysys.portal.dashboard.service.DashboardService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Agent dashboard; same paths as legacy {@code v2.dashboard.controller.DashboardController}. */
@RestController
@RequestMapping("/v2/dashboard")
@RequiredArgsConstructor
public class DashboardController {

    private final DashboardService dashboardService;

    @GetMapping("/userDetails")
    public LoggedUserResponse userDetails(@AuthenticationPrincipal PortalSessionUser agent) {
        return dashboardService.userDetails(agent);
    }

    @GetMapping("/wallet")
    public WalletResponse wallet(@AuthenticationPrincipal PortalSessionUser agent) {
        return dashboardService.wallet(agent);
    }

    @GetMapping("/flight-report")
    public FlightReportResponse flightReport(@AuthenticationPrincipal PortalSessionUser agent,
                                             @RequestParam String periodTime) {
        return dashboardService.flightReport(agent, periodTime);
    }

    @GetMapping("/todo-list")
    public List<TaskResponse> tasks(@AuthenticationPrincipal PortalSessionUser agent) {
        return dashboardService.tasks(agent);
    }

    @PostMapping("/todo-list")
    public MessageResponse saveTask(@AuthenticationPrincipal PortalSessionUser agent, @RequestBody TaskRequest request) {
        return dashboardService.saveTask(agent, request);
    }

    @DeleteMapping("/todo-list")
    public MessageResponse deleteTask(@AuthenticationPrincipal PortalSessionUser agent, @RequestParam Integer taskId) {
        return dashboardService.deleteTask(agent, taskId);
    }

    @GetMapping("/knowledge-base")
    public List<KnowledgeBaseItem> knowledgeBase(@AuthenticationPrincipal PortalSessionUser agent) {
        return dashboardService.knowledgeBase(agent);
    }

    @PatchMapping("/knowledge-base/{id}/viewed")
    public void knowledgeBaseViewed(@AuthenticationPrincipal PortalSessionUser agent, @PathVariable Integer id) {
        dashboardService.markKnowledgeBaseViewed(agent, id);
    }
}
