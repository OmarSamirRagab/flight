package com.odeysys.admin.agencyassignment.controller;

import com.odeysys.admin.agencyassignment.dto.AssignmentDetails;
import com.odeysys.admin.agencyassignment.dto.AssignmentRequest;
import com.odeysys.admin.agencyassignment.dto.AssignmentRow;
import com.odeysys.admin.agencyassignment.service.AgencyAssignmentService;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.common.web.PaginatedResponse;
import jakarta.servlet.http.HttpServletResponse;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Attributes of agency categories given to agencies; same paths and bodies as legacy {@code AgencyAssignmentController}. */
@RestController
@RequestMapping("/Admin2/agency-assignment")
@RequiredArgsConstructor
public class AgencyAssignmentController {

    private final AgencyAssignmentService service;

    /** {@code status}: 1 active, 0 inactive, -1 both. */
    @GetMapping
    public PaginatedResponse<AssignmentRow> search(@RequestParam(required = false) List<Integer> categoryIds,
                                                   @RequestParam(required = false) List<Integer> attributeIds,
                                                   @RequestParam(defaultValue = "1") int status,
                                                   @RequestParam(defaultValue = "1") Integer page,
                                                   @RequestParam(defaultValue = "10") Integer size) {
        return service.search(categoryIds, attributeIds, status, page, size);
    }

    @GetMapping("/export")
    public void export(@RequestParam List<Integer> categoryIds, @RequestParam(required = false) List<Integer> attributeIds,
                       HttpServletResponse response) {
        service.export(categoryIds, attributeIds).writeTo(response, "Agency_Assignment_Report.xls");
    }

    /** {@code fullData}: with the agencies, their branches and countries. */
    @GetMapping("/{id}")
    public AssignmentDetails get(@PathVariable int id, @RequestParam(defaultValue = "false") boolean fullData) {
        return service.get(id, fullData);
    }

    /** Answers the id of the new assignment. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public int create(@AuthenticationPrincipal AdminSessionUser user, @RequestBody @Valid AssignmentRequest request) {
        return service.create(user, request);
    }

    @PutMapping("/{id}/overwrite")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void overwrite(@AuthenticationPrincipal AdminSessionUser user, @PathVariable int id,
                          @RequestBody @Valid AssignmentRequest request) {
        service.overwrite(user, id, request);
    }

    @PatchMapping("/{id}/assign")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void assign(@AuthenticationPrincipal AdminSessionUser user, @PathVariable int id,
                       @RequestBody @Valid AssignmentRequest request) {
        service.assign(user, id, request);
    }

    @PatchMapping("/{id}/unassign")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unassign(@AuthenticationPrincipal AdminSessionUser user, @PathVariable int id,
                         @RequestBody @Valid AssignmentRequest request) {
        service.unassign(user, id, request);
    }

    /** Switches the status when no {@code status} is sent. */
    @PatchMapping("/{id}/status")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void updateStatus(@AuthenticationPrincipal AdminSessionUser user, @PathVariable int id,
                             @RequestParam(required = false) Integer status) {
        service.updateStatus(user, id, status);
    }
}
