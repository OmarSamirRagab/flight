package com.odeysys.portal.booking.controller;

import com.odeysys.common.flight.service.FareRecheckService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.FareRecheckRequest;
import com.odeysys.portal.booking.dto.FareRecheckResponse;
import com.odeysys.portal.booking.service.FareRecheckPortalService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Fare recheck before booking or holding; same paths as legacy {@code BookingControllerV2}. Both answer the same until
 * the supplier fare check is ported (see {@link FareRecheckService}).
 */
@RestController
@RequestMapping("/v2/booking")
@RequiredArgsConstructor
public class FareRecheckController {

    private final FareRecheckPortalService service;

    @PostMapping("/fare-recheck-book")
    public FareRecheckResponse fareRecheckBook(@AuthenticationPrincipal PortalSessionUser user,
                                               @RequestHeader(value = FareConfirmationController.FLIGHT_TOKEN_HEADER,
                                                       required = false) String flightToken,
                                               @RequestBody(required = false) FareRecheckRequest request) {
        return service.recheck(user, flightToken, request, FareRecheckService.Mode.BOOK);
    }

    @PostMapping("/fare-recheck-hold")
    public FareRecheckResponse fareRecheckHold(@AuthenticationPrincipal PortalSessionUser user,
                                               @RequestHeader(value = FareConfirmationController.FLIGHT_TOKEN_HEADER,
                                                       required = false) String flightToken,
                                               @RequestBody(required = false) FareRecheckRequest request) {
        return service.recheck(user, flightToken, request, FareRecheckService.Mode.HOLD);
    }
}
