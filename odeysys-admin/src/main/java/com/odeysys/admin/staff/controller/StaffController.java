package com.odeysys.admin.staff.controller;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.staff.dto.StaffApprovalRequest;
import com.odeysys.admin.staff.dto.StaffDetails;
import com.odeysys.admin.staff.dto.StaffRequest;
import com.odeysys.admin.staff.dto.StaffRow;
import com.odeysys.admin.staff.dto.StaffSearchRequest;
import com.odeysys.admin.staff.dto.StaffStatusRequest;
import com.odeysys.admin.staff.service.StaffService;
import com.odeysys.common.web.PaginatedResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Admin users (staff); same paths and bodies as legacy {@code StaffControllerV2}. */
@RestController
@RequestMapping("/Admin2/Staff")
@RequiredArgsConstructor
public class StaffController {

    /** {@code userId} the frontend sends for a staff member that is not saved yet. */
    private static final int NEW_STAFF = -1;

    private final StaffService staffService;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public void create(@AuthenticationPrincipal AdminSessionUser user, @RequestBody @Valid StaffRequest request) {
        staffService.create(user, request);
    }

    @PutMapping("/{staffId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void update(@AuthenticationPrincipal AdminSessionUser user, @PathVariable int staffId,
                       @RequestBody @Valid StaffRequest request) {
        staffService.update(user, staffId, request);
    }

    @PutMapping("/approve-reject/{staffId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void approveOrReject(@AuthenticationPrincipal AdminSessionUser user, @PathVariable int staffId,
                                @RequestBody @Valid StaffApprovalRequest request) {
        staffService.approveOrReject(user, staffId, request);
    }

    @PutMapping("/enable-disable/{staffId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changeStatus(@AuthenticationPrincipal AdminSessionUser user, @PathVariable int staffId,
                             @RequestBody @Valid StaffStatusRequest request) {
        staffService.changeStatus(user, staffId, request.status());
    }

    @PostMapping("/search")
    public PaginatedResponse<StaffRow> search(@AuthenticationPrincipal AdminSessionUser user,
                                              @RequestBody @Valid StaffSearchRequest request,
                                              @RequestParam(required = false) Integer page,
                                              @RequestParam(required = false) Integer size) {
        return staffService.search(user, request, page, size);
    }

    @GetMapping("/{staffId}")
    public StaffDetails get(@AuthenticationPrincipal AdminSessionUser user, @PathVariable int staffId) {
        return staffService.get(user, staffId);
    }

    @GetMapping("/isUserNameExist")
    public boolean userNameExists(@RequestParam String userName, @RequestParam(required = false) Integer userId) {
        return staffService.userNameExists(userName, userId);
    }

    /** Legacy only checks the format here: true means "not usable". */
    @GetMapping("/isEmailExist")
    public ResponseEntity<Boolean> emailExists(@RequestParam String email, @RequestParam int userId) {
        if (email.isEmpty() || (userId <= 0 && userId != NEW_STAFF)) {
            return ResponseEntity.badRequest().body(true);
        }
        return ResponseEntity.ok(!email.matches(StaffRequest.EMAIL));
    }
}
