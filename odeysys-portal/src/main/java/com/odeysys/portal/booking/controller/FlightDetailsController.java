package com.odeysys.portal.booking.controller;

import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.service.FlightDetailsPortalService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Legacy {@code BookingControllerV2.getFlightDetails}. */
@RestController
@RequestMapping("/v2/booking")
@RequiredArgsConstructor
public class FlightDetailsController {

    private final FlightDetailsPortalService service;

    @PostMapping("/flight-details")
    public FlightDetailsPortalService.Response flightDetails(@AuthenticationPrincipal PortalSessionUser user,
                                                             @RequestBody FlightDetailsPortalService.Request request) {
        return service.details(user, request);
    }
}
