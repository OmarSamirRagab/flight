package com.odeysys.admin.agency.controller;

import com.odeysys.admin.agency.dto.AgenciesOfBranchesRequest;
import com.odeysys.admin.agency.dto.AgencyApprovalRequest;
import com.odeysys.admin.agency.dto.AgencyApprovalResult;
import com.odeysys.admin.agency.dto.AgencyDetails;
import com.odeysys.admin.agency.dto.AgencyNameAndCode;
import com.odeysys.admin.agency.dto.AgencyOption;
import com.odeysys.admin.agency.dto.AgencyRequest;
import com.odeysys.admin.agency.dto.AgencyRow;
import com.odeysys.admin.agency.dto.AgencySearchRequest;
import com.odeysys.admin.agency.dto.AgencyStaffOption;
import com.odeysys.admin.agency.dto.AgencyStaffRequest;
import com.odeysys.admin.agency.service.AgencyApprovalService;
import com.odeysys.admin.agency.service.AgencyDetailsService;
import com.odeysys.admin.agency.service.AgencyFormService;
import com.odeysys.admin.agency.service.AgencyService;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.dto.IdName;
import com.odeysys.common.web.PaginatedResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Agencies; same paths and bodies as legacy {@code AgencyControllerV2}. */
@RestController
@RequestMapping("/Admin2/agency")
@RequiredArgsConstructor
public class AgencyController {

    private final AgencyService agencyService;
    private final AgencyDetailsService detailsService;
    private final AgencyApprovalService approvalService;
    private final AgencyFormService formService;

    /** {@code sorted=SortByName} sorts by name, anything else by last change. */
    @PostMapping("/search")
    public PaginatedResponse<AgencyRow> search(@AuthenticationPrincipal AdminSessionUser user,
                                               @RequestBody @Valid AgencySearchRequest request,
                                               @RequestParam(required = false) Integer page,
                                               @RequestParam(required = false) Integer size,
                                               @RequestParam(required = false) String sorted) {
        return agencyService.search(user, request, page, size, sorted);
    }

    /** The {@code Idempotency-Key} stops a double click from adding the agency twice. */
    @PostMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void add(@AuthenticationPrincipal AdminSessionUser user, @RequestBody AgencyRequest request,
                    @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        formService.add(user, request, idempotencyKey);
    }

    /** Saves the whole form; with {@code approvalStatus} 1 or 2 it also approves or rejects the agency. */
    @PutMapping("/{agencyId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void update(@AuthenticationPrincipal AdminSessionUser user, @PathVariable int agencyId,
                       @RequestBody AgencyRequest request) {
        formService.update(user, agencyId, request);
    }

    /** {@code agencyId} is the agency's group. */
    @GetMapping("/{agencyId}")
    public AgencyDetails get(@AuthenticationPrincipal AdminSessionUser user, @PathVariable int agencyId) {
        return detailsService.get(user, agencyId);
    }

    /** The agency drop-down of most admin pages. */
    @PostMapping("/by-branch")
    public List<AgencyOption> ofBranches(@AuthenticationPrincipal AdminSessionUser user,
                                         @RequestBody AgenciesOfBranchesRequest request,
                                         @RequestParam(required = false) String sorted,
                                         @RequestParam(required = false) String search) {
        return agencyService.ofBranches(user, request, sorted, search);
    }

    @GetMapping("/agencies")
    public List<AgencyNameAndCode> active(@AuthenticationPrincipal AdminSessionUser user) {
        return agencyService.active(user);
    }

    @PostMapping("/staff")
    public List<AgencyStaffOption> staff(@AuthenticationPrincipal AdminSessionUser user,
                                         @RequestBody AgencyStaffRequest request) {
        return agencyService.staff(user, request.agencyIds());
    }

    /** Despite its name, true when the name is already taken in the branch; the frontend relies on that. */
    @GetMapping("/is-unique-name")
    public boolean nameExists(@RequestParam Integer branchId, @RequestParam String agencyName,
                              @RequestParam(required = false) Integer agencyId) {
        return agencyService.nameExists(branchId, agencyName, agencyId);
    }

    @GetMapping("/product-options")
    public List<IdName> products() {
        return agencyService.products();
    }

    @PatchMapping("/approveOrReject")
    public AgencyApprovalResult approveOrReject(@AuthenticationPrincipal AdminSessionUser user,
                                                @RequestBody @Valid AgencyApprovalRequest request) {
        return approvalService.approveOrReject(user, request);
    }
}
