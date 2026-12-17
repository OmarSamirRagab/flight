package com.odeysys.admin.operatingcountry.controller;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.operatingcountry.dto.OperatingCountryRow;
import com.odeysys.admin.operatingcountry.service.OperatingCountryService;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Operating countries; same path and body as legacy {@code OrganizationControllerV2}. Only the list is ported. */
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
}
