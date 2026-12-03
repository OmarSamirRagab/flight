package com.odeysys.portal.traveller.controller;

import com.odeysys.common.web.PaginatedResponse;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.traveller.dto.Passenger;
import com.odeysys.portal.traveller.service.PaxSearchService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /v2/pax/searchPaxByName}: saved travellers for the passenger form, filtered by passenger type at the
 * journey date. Port of legacy {@code PaxControllerV2} / {@code PaxServiceV2Impl} / {@code PaxMapper}.
 */
@RestController
@RequiredArgsConstructor
public class PaxSearchController {

    private final PaxSearchService service;

    @GetMapping("/v2/pax/searchPaxByName")
    public PaginatedResponse<Passenger> search(@AuthenticationPrincipal PortalSessionUser user,
                                               @RequestParam String inputVal,
                                               @RequestParam(required = false) String journeyDate,
                                               @RequestParam(defaultValue = "1") int page,
                                               @RequestParam(defaultValue = "10") int size,
                                               @RequestParam(defaultValue = "ADT") String passengerType) {
        return service.search(user, inputVal, journeyDate, page, size, passengerType);
    }
}
