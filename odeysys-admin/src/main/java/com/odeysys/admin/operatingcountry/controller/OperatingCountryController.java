package com.odeysys.admin.operatingcountry.controller;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.operatingcountry.dto.OperatingCountryApproval;
import com.odeysys.admin.operatingcountry.dto.OperatingCountryDetails;
import com.odeysys.admin.operatingcountry.dto.OperatingCountryRequest;
import com.odeysys.admin.operatingcountry.dto.OperatingCountryRow;
import com.odeysys.admin.operatingcountry.dto.OperatingCountryUpdate;
import com.odeysys.admin.operatingcountry.service.OperatingCountryService;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Operating countries, identified by their group; same paths and bodies as legacy {@code OrganizationControllerV2}. */
@RestController
@RequestMapping("/Admin2/operatingCountry")
@RequiredArgsConstructor
public class OperatingCountryController {

    private final OperatingCountryService operatingCountryService;

    @GetMapping
    public PaginatedResponse<OperatingCountryRow> search(@AuthenticationPrincipal AdminSessionUser user,
                                                         @RequestParam(required = false) String operatingCountryName,
                                                         @RequestParam(required = false) Integer countryId,
                                                         @RequestParam Integer status,
                                                         @RequestParam(required = false) Integer page,
                                                         @RequestParam(required = false) Integer size) {
        return operatingCountryService.search(user, operatingCountryName, countryId, status, page, size);
    }

    @GetMapping("/{id}")
    public OperatingCountryDetails get(@PathVariable int id) {
        return operatingCountryService.get(id);
    }

    @GetMapping("/check-duplicate")
    public boolean isDuplicate(@RequestParam String operatingCountryName, @RequestParam(required = false) Integer groupId) {
        return operatingCountryService.isDuplicate(operatingCountryName, groupId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public void add(@AuthenticationPrincipal AdminSessionUser user, @RequestBody @Valid OperatingCountryRequest request) {
        operatingCountryService.add(user, request);
    }

    @PutMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void update(@AuthenticationPrincipal AdminSessionUser user, @PathVariable int id,
                       @RequestBody @Valid OperatingCountryUpdate request) {
        operatingCountryService.update(user, id, request);
    }

    @PatchMapping("/approveOrReject")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void approveOrReject(@AuthenticationPrincipal AdminSessionUser user,
                                @RequestBody @Valid OperatingCountryApproval request) {
        operatingCountryService.approveOrReject(user, request);
    }
}
