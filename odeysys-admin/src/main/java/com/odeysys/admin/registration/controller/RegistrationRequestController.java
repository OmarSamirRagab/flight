package com.odeysys.admin.registration.controller;

import com.odeysys.admin.agency.dto.AgencyDetails;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.registration.dto.RegistrationRow;
import com.odeysys.admin.registration.dto.RegistrationSearch;
import com.odeysys.admin.registration.dto.RegistrationStatusRequest;
import com.odeysys.admin.registration.service.RegistrationRequestService;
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

/** Agencies that registered on the portal; same paths and bodies as legacy {@code AgencyRegistrationControllerV2}. */
@RestController
@RequestMapping("/Admin2/registrationRequest")
@RequiredArgsConstructor
public class RegistrationRequestController {

    private final RegistrationRequestService requestService;

    @GetMapping
    public PaginatedResponse<RegistrationRow> search(@RequestParam(required = false) String agencyName,
                                                     @RequestParam(required = false) String contactName,
                                                     @RequestParam(required = false) String requestDate,
                                                     @RequestParam(required = false) String email,
                                                     @RequestParam Integer agencyRegistrationStatus,
                                                     @RequestParam(required = false) Integer page,
                                                     @RequestParam(required = false) Integer size) {
        return requestService.search(new RegistrationSearch(agencyName, contactName, requestDate, email, agencyRegistrationStatus),
                page, size);
    }

    /** What the agency form starts with when an agency is added for the request. */
    @GetMapping("/{id}")
    public AgencyDetails get(@PathVariable int id) {
        return requestService.get(id);
    }

    @PatchMapping("/approvalStatus/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void updateStatus(@AuthenticationPrincipal AdminSessionUser user, @PathVariable int id,
                             @RequestBody @Valid RegistrationStatusRequest request) {
        requestService.updateStatus(user, id, request);
    }
}
