package com.odeysys.portal.booking.controller;

import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.BookAndHoldRequest;
import com.odeysys.portal.booking.dto.BookAndHoldResponse;
import com.odeysys.portal.booking.service.HoldBookingPortalService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Book-and-hold; same path as legacy {@code BookingControllerV2.saveBookAndHold}. */
@RestController
@RequestMapping("/v2/booking")
@RequiredArgsConstructor
public class HoldBookingController {

    private final HoldBookingPortalService service;

    @PostMapping("/save-book-and-hold")
    public BookAndHoldResponse saveBookAndHold(@AuthenticationPrincipal PortalSessionUser user,
                                               @RequestHeader(value = FareConfirmationController.FLIGHT_TOKEN_HEADER,
                                                       required = false) String flightToken,
                                               @RequestBody(required = false) BookAndHoldRequest request) {
        return service.hold(user, flightToken, request);
    }
}
