package com.odeysys.admin.location.controller;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.location.dto.StateRow;
import com.odeysys.admin.location.dto.StateSearchRequest;
import com.odeysys.admin.location.service.LocationService;
import com.odeysys.common.web.PaginatedResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** States; same path and bodies as legacy {@code StateControllerV2}. Only the search is ported. */
@RestController
@RequestMapping("/Master2/state")
@RequiredArgsConstructor
public class StateController {

    private final LocationService locationService;

    @PostMapping("/search")
    public PaginatedResponse<StateRow> search(@AuthenticationPrincipal AdminSessionUser user,
                                              @RequestBody @Valid StateSearchRequest request,
                                              @RequestParam(required = false) Integer page,
                                              @RequestParam(required = false) Integer size) {
        return locationService.states(user, request, page, size);
    }
}
