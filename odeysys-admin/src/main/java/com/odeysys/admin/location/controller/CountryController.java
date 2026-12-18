package com.odeysys.admin.location.controller;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.location.dto.CodedRow;
import com.odeysys.admin.location.service.LocationService;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Countries; same path and body as legacy {@code CountryControllerV2}. Only the search is ported. */
@RestController
@RequestMapping("/Master2/country")
@RequiredArgsConstructor
public class CountryController {

    private final LocationService locationService;

    @GetMapping("/searchCountry")
    public PaginatedResponse<CodedRow> search(@AuthenticationPrincipal AdminSessionUser user,
                                              @RequestParam(required = false) String countryName,
                                              @RequestParam(required = false) String countryCode,
                                              @RequestParam Integer status,
                                              @RequestParam(required = false) Integer page,
                                              @RequestParam(required = false) Integer size) {
        return locationService.countries(user, countryCode, countryName, status, page, size);
    }
}
