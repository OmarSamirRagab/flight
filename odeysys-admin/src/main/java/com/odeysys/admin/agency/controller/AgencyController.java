package com.odeysys.admin.agency.controller;

import com.odeysys.admin.agency.dto.AgencyRow;
import com.odeysys.admin.agency.dto.AgencySearchRequest;
import com.odeysys.admin.agency.service.AgencyService;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.common.web.PaginatedResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Agencies; same path and bodies as legacy {@code AgencyControllerV2}. Only the search is ported. */
@RestController
@RequestMapping("/Admin2/agency")
@RequiredArgsConstructor
public class AgencyController {

    private final AgencyService agencyService;

    /** {@code sorted=SortByName} sorts by name, anything else by last change. */
    @PostMapping("/search")
    public PaginatedResponse<AgencyRow> search(@AuthenticationPrincipal AdminSessionUser user,
                                               @RequestBody @Valid AgencySearchRequest request,
                                               @RequestParam(required = false) Integer page,
                                               @RequestParam(required = false) Integer size,
                                               @RequestParam(required = false) String sorted) {
        return agencyService.search(user, request, page, size, sorted);
    }
}
