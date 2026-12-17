package com.odeysys.admin.location.controller;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.location.dto.CityRow;
import com.odeysys.admin.location.dto.CitySearch;
import com.odeysys.admin.location.service.LocationService;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Cities; same path and body as legacy {@code CityControllerV2}. Only the search is ported. */
@RestController
@RequestMapping("/Master2/city")
@RequiredArgsConstructor
public class CityController {

    private final LocationService locationService;

    @GetMapping("/searchCity")
    public PaginatedResponse<CityRow> search(@AuthenticationPrincipal AdminSessionUser user,
                                             @RequestParam(required = false) Integer stateId,
                                             @RequestParam(required = false) String stateCode,
                                             @RequestParam(required = false) Integer countryId,
                                             @RequestParam(required = false) String cityName,
                                             @RequestParam(required = false) String cityCode,
                                             @RequestParam Integer status,
                                             @RequestParam(required = false) Integer page,
                                             @RequestParam(required = false) Integer size) {
        return locationService.cities(user, new CitySearch(stateId, stateCode, countryId, cityName, cityCode, status), page, size);
    }
}
