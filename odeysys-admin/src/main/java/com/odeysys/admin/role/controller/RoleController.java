package com.odeysys.admin.role.controller;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.role.dto.RoleApprovalRequest;
import com.odeysys.admin.role.dto.RoleCopyRequest;
import com.odeysys.admin.role.dto.RoleCreateRequest;
import com.odeysys.admin.role.dto.RoleDetails;
import com.odeysys.admin.role.dto.RoleRow;
import com.odeysys.admin.role.dto.RoleStatusRequest;
import com.odeysys.admin.role.dto.RoleUpdateRequest;
import com.odeysys.admin.role.service.RoleService;
import com.odeysys.common.web.PaginatedResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Roles and their permissions; same paths and bodies as legacy {@code RoleControllerV2}. */
@RestController
@RequestMapping("/Admin2/role")
@RequiredArgsConstructor
public class RoleController {

    private final RoleService roleService;

    @GetMapping("/search")
    public PaginatedResponse<RoleRow> search(@AuthenticationPrincipal AdminSessionUser user,
                                             @RequestParam(required = false) String name,
                                             @RequestParam Integer status,
                                             @RequestParam(required = false) Integer page,
                                             @RequestParam(required = false) Integer size) {
        return roleService.search(user, name, status, page, size);
    }

    /** 404 without a body for an unknown role. */
    @GetMapping("/{roleId}")
    public ResponseEntity<RoleDetails> get(@PathVariable Integer roleId) {
        return ResponseEntity.of(roleService.get(roleId));
    }

    @GetMapping("/checkNameIsExist")
    public boolean nameExists(@RequestParam String name) {
        return roleService.nameExists(name);
    }

    @PostMapping("/add")
    @ResponseStatus(HttpStatus.CREATED)
    public void add(@AuthenticationPrincipal AdminSessionUser user, @RequestBody @Valid RoleCreateRequest request) {
        roleService.add(user, request);
    }

    @PostMapping("/copy")
    @ResponseStatus(HttpStatus.CREATED)
    public void copy(@AuthenticationPrincipal AdminSessionUser user, @RequestBody @Valid RoleCopyRequest request) {
        roleService.copy(user, request);
    }

    @PutMapping("/update/{roleId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void update(@AuthenticationPrincipal AdminSessionUser user, @PathVariable Integer roleId,
                       @RequestBody @Valid RoleUpdateRequest request) {
        roleService.update(user, roleId, request);
    }

    @PatchMapping("/approvalStatus/{roleId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void approveOrReject(@AuthenticationPrincipal AdminSessionUser user, @PathVariable Integer roleId,
                                @RequestBody @Valid RoleApprovalRequest request) {
        roleService.approveOrReject(user, roleId, request);
    }

    @PatchMapping("/updateStatus/{roleId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changeStatus(@AuthenticationPrincipal AdminSessionUser user, @PathVariable Integer roleId,
                             @RequestBody @Valid RoleStatusRequest request) {
        roleService.changeStatus(user, roleId, request.status());
    }
}
