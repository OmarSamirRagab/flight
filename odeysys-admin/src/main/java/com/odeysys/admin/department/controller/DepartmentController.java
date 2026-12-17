package com.odeysys.admin.department.controller;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.department.dto.DepartmentApprovalRequest;
import com.odeysys.admin.department.dto.DepartmentDetails;
import com.odeysys.admin.department.dto.DepartmentRequest;
import com.odeysys.admin.department.dto.DepartmentRow;
import com.odeysys.admin.department.dto.DepartmentStatusRequest;
import com.odeysys.admin.department.dto.QueueItem;
import com.odeysys.admin.department.service.DepartmentService;
import com.odeysys.common.web.PaginatedResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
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

import java.util.List;

/** Company departments; same paths and bodies as legacy {@code DepartmentControllerV2}. */
@RestController
@RequestMapping("/Admin2/department")
@RequiredArgsConstructor
public class DepartmentController {

    private final DepartmentService departmentService;

    @GetMapping("/searchDepartmentResult")
    public PaginatedResponse<DepartmentRow> search(@AuthenticationPrincipal AdminSessionUser user,
                                                   @RequestParam(required = false) String departmentName,
                                                   @RequestParam Integer status,
                                                   @RequestParam(required = false) Integer page,
                                                   @RequestParam(required = false) Integer size) {
        return departmentService.search(user, departmentName, status, page, size);
    }

    @GetMapping("/{departmentId}")
    public DepartmentDetails get(@PathVariable Integer departmentId) {
        return departmentService.get(departmentId);
    }

    @GetMapping("/getQueueList")
    public List<QueueItem> queues() {
        return departmentService.queues();
    }

    @GetMapping("/check-duplicate")
    public boolean isDuplicate(@RequestParam String departmentName,
                               @RequestParam(required = false) Integer departmentId) {
        return departmentService.isDuplicate(departmentName, departmentId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public void add(@AuthenticationPrincipal AdminSessionUser user, @RequestBody @Valid DepartmentRequest request) {
        departmentService.add(user, request);
    }

    @PutMapping("/{departmentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void update(@AuthenticationPrincipal AdminSessionUser user, @PathVariable Integer departmentId,
                       @RequestBody @Valid DepartmentRequest request) {
        departmentService.update(user, departmentId, request);
    }

    @PatchMapping("/approveOrReject/{departmentId}")
    public ResponseEntity<Void> approveOrReject(@AuthenticationPrincipal AdminSessionUser user,
                                                @PathVariable Integer departmentId,
                                                @RequestBody DepartmentApprovalRequest request) {
        return departmentService.approveOrReject(user, departmentId, request)
                ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }

    @PatchMapping("/activateOrDeactivate/{departmentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changeStatus(@PathVariable Integer departmentId, @RequestBody DepartmentStatusRequest request) {
        departmentService.changeStatus(departmentId, request.status());
    }

    @DeleteMapping("/deleteDepartment/{departmentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Integer departmentId) {
        departmentService.delete(departmentId);
    }
}
