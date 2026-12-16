package com.odeysys.portal.booking.controller;

import com.odeysys.common.flight.dto.SeatMapResponse;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.BundlesResponse;
import com.odeysys.portal.booking.dto.ExtrasRequest;
import com.odeysys.portal.booking.dto.SsrQuoteResponse;
import com.odeysys.portal.booking.service.AncillaryPortalService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Extras of the flight of the header {@code FlightToken}; same paths as legacy {@code BookingControllerV2}. */
@RestController
@RequestMapping("/v2/booking")
@RequiredArgsConstructor
public class AncillaryController {

    private final AncillaryPortalService service;

    @GetMapping("/bundles")
    public BundlesResponse bundles(@AuthenticationPrincipal PortalSessionUser user,
                                   @RequestHeader(value = FareConfirmationController.FLIGHT_TOKEN_HEADER,
                                           required = false) String flightToken) {
        return service.bundles(user, flightToken);
    }

    @PostMapping("/ssr-quote")
    public SsrQuoteResponse ssrQuote(@AuthenticationPrincipal PortalSessionUser user,
                                     @RequestHeader(value = FareConfirmationController.FLIGHT_TOKEN_HEADER,
                                             required = false) String flightToken,
                                     @RequestBody(required = false) ExtrasRequest request) {
        return service.ssrQuote(user, flightToken, request);
    }

    @PostMapping("/seat-map")
    public SeatMapResponse seatMap(@AuthenticationPrincipal PortalSessionUser user,
                                   @RequestHeader(value = FareConfirmationController.FLIGHT_TOKEN_HEADER,
                                           required = false) String flightToken,
                                   @RequestBody(required = false) ExtrasRequest request) {
        return service.seatMap(user, flightToken, request);
    }
}
